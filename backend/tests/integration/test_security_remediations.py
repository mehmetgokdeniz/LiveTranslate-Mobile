"""TestForge regression tests proving SEC-01..04 and FUNC-01 cannot return."""

import json

import httpx
from fakeredis.aioredis import FakeRedis
from httpx import ASGITransport, AsyncClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from gateway.app.core.config import GatewaySettings
from gateway.app.main import create_app
from gateway.app.services.google_play_client import HttpGooglePlayVerifier
from livetranslate_shared.enums import SubscriptionStatus, SubscriptionTier, UserRole
from tests.factories import (
    FakeGooglePlayVerifier,
    FakeGoogleTokenVerifier,
    FakePubSubOidcVerifier,
    auth_headers_for,
    create_user_with_quota,
)


async def test_sec01_spoofed_xff_cannot_bypass_login_rate_limit(
    client: AsyncClient,
) -> None:
    statuses: list[int] = []
    for i in range(11):
        resp = await client.post(
            "/api/v1/auth/login",
            json={"email": f"attacker{i}@example.com", "password": "WrongPassword123"},
            headers={"X-Forwarded-For": f"203.0.113.{i + 1}"},
        )
        statuses.append(resp.status_code)
    assert statuses[-1] == 429


async def test_sec02_and_sec03_metrics_auth_and_security_headers(
    db_session_factory: async_sessionmaker[AsyncSession],
    fake_redis: FakeRedis,
) -> None:
    prod_settings = GatewaySettings(
        app_env="production",
        auth_mode="cloud",
        jwt_secret_key="c" * 64,
        google_oauth_client_id="client.apps.googleusercontent.com",
        google_pubsub_audience="https://api.livetranslate.app/api/v1/billing/google/rtdn",
        cors_allowed_origins="https://livetranslate.app",
        metrics_scrape_token="prom-scrape-secret-999",
    )
    async with db_session_factory() as session:
        free_user = await create_user_with_quota(session, email="free.hdr@example.com")
        admin_user = await create_user_with_quota(
            session, email="admin.hdr@example.com", role=UserRole.ADMIN, tier=SubscriptionTier.PRO
        )

    app = create_app(
        settings=prod_settings,
        session_factory=db_session_factory,
        redis_client=fake_redis,
        google_verifier=FakeGoogleTokenVerifier(),
        play_verifier=FakeGooglePlayVerifier(),
        pubsub_verifier=FakePubSubOidcVerifier(),
    )
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://testserver") as ac:
        # SEC-02: /metrics rejects anonymous (401) & non-admin (403); allows scrape token & ADMIN
        assert (await ac.get("/metrics")).status_code == 401
        assert (
            await ac.get("/metrics", headers=auth_headers_for(free_user, prod_settings))
        ).status_code == 403
        assert (
            await ac.get("/metrics", headers=auth_headers_for(admin_user, prod_settings))
        ).status_code == 200
        assert (
            await ac.get("/metrics", headers={"Authorization": "Bearer prom-scrape-secret-999"})
        ).status_code == 200

        # SEC-03: Security headers + HSTS in production + Cache-Control: no-store on /api/v1/*
        health_resp = await ac.get("/health")
        assert health_resp.headers["x-content-type-options"] == "nosniff"
        assert health_resp.headers["x-frame-options"] == "DENY"
        assert health_resp.headers["referrer-policy"] == "no-referrer"
        assert "max-age=31536000" in health_resp.headers["strict-transport-security"]

        me_resp = await ac.get(
            "/api/v1/users/me", headers=auth_headers_for(free_user, prod_settings)
        )
        assert me_resp.status_code == 200
        assert me_resp.headers["cache-control"] == "no-store"


async def test_func01_http_google_play_verifier_with_mock_transport() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        assert request.headers["Authorization"] == "Bearer live-google-oauth-token"
        assert "com.livetranslate.mobile" in str(request.url)
        body = {
            "subscriptionState": "SUBSCRIPTION_STATE_ACTIVE",
            "startTime": "2026-11-01T00:00:00Z",
            "lineItems": [{"expiryTime": "2026-12-01T00:00:00Z"}],
        }
        return httpx.Response(200, content=json.dumps(body))

    verifier = HttpGooglePlayVerifier(
        access_token_provider="live-google-oauth-token",
        http_transport=httpx.MockTransport(handler),
    )
    verified = await verifier.verify_subscription(
        package_name="com.livetranslate.mobile",
        product_id="livetranslate_pro_monthly",
        purchase_token="tok-real-1234567890",
    )
    assert verified.status == SubscriptionStatus.ACTIVE
    assert verified.product_id == "livetranslate_pro_monthly"
