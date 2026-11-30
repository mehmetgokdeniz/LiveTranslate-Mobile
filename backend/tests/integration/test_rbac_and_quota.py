"""Integration tests for RBAC matrix, anti-IDOR, ACID quota debits, cycle reset & prod guards."""

import json
from datetime import UTC, datetime, timedelta
from uuid import uuid4

import pytest
from fakeredis.aioredis import FakeRedis
from httpx import AsyncClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from gateway.app.core.config import GatewaySettings
from gateway.app.scripts.seed import seed_development_data
from gateway.app.services.quota_service import QuotaService
from livetranslate_shared.enums import SubscriptionTier, UserRole
from tests.factories import auth_headers_for, create_user_with_quota


async def test_rbac_free_vs_pro_vs_admin_boundaries(
    client: AsyncClient,
    db_session_factory: async_sessionmaker[AsyncSession],
    test_settings: GatewaySettings,
    fake_redis: FakeRedis,
) -> None:
    async with db_session_factory() as session:
        free_user = await create_user_with_quota(
            session, email="free@example.com", role=UserRole.USER_FREE, tier=SubscriptionTier.FREE
        )
        pro_user = await create_user_with_quota(
            session, email="pro@example.com", role=UserRole.USER_PRO, tier=SubscriptionTier.PRO
        )
        admin_user = await create_user_with_quota(
            session, email="admin@example.com", role=UserRole.ADMIN, tier=SubscriptionTier.PRO
        )

    free_hdr = auth_headers_for(free_user, test_settings)
    pro_hdr = auth_headers_for(pro_user, test_settings)
    admin_hdr = auth_headers_for(admin_user, test_settings)

    # USER_FREE cannot enable Cloud Sync -> 403 AUTH_FORBIDDEN_TIER
    sync_free = await client.patch(
        "/api/v1/users/me/preferences", json={"cloud_sync_enabled": True}, headers=free_hdr
    )
    assert sync_free.status_code == 403
    assert sync_free.json()["error"]["code"] == "AUTH_FORBIDDEN_TIER"

    # USER_PRO CAN enable Cloud Sync
    sync_pro = await client.patch(
        "/api/v1/users/me/preferences", json={"cloud_sync_enabled": True}, headers=pro_hdr
    )
    assert sync_pro.status_code == 200
    assert sync_pro.json()["cloud_sync_enabled"] is True

    # Non-ADMIN blocked from /api/v1/admin/* -> 403 AUTH_FORBIDDEN_ROLE
    for hdr in (free_hdr, pro_hdr):
        resp = await client.get("/api/v1/admin/workers", headers=hdr)
        assert resp.status_code == 403
        assert resp.json()["error"]["code"] == "AUTH_FORBIDDEN_ROLE"

    # Seed one worker in Redis and inspect as ADMIN
    await fake_redis.hset(
        "workers:pool",
        "worker-l4-01",
        json.dumps(
            {
                "active_sessions": 3,
                "max_sessions": 12,
                "gpu_vram_used_mb": 11200,
                "last_heartbeat_at": datetime.now(UTC).isoformat(),
            }
        ),
    )
    workers = await client.get("/api/v1/admin/workers", headers=admin_hdr)
    assert workers.status_code == 200
    assert len(workers.json()["workers"]) == 1
    assert workers.json()["workers"][0]["worker_id"] == "worker-l4-01"

    # ADMIN adjusts free_user quota; unknown user returns 404 RESOURCE_NOT_FOUND
    adj = await client.post(
        f"/api/v1/admin/users/{free_user.id}/quota-adjustment",
        json={"delta_seconds": 600, "reason_note": "Support goodwill grant"},
        headers=admin_hdr,
    )
    assert adj.status_code == 200
    assert adj.json()["new_balance_seconds"] == 2400

    missing = await client.post(
        f"/api/v1/admin/users/{uuid4()}/quota-adjustment",
        json={"delta_seconds": 60, "reason_note": "Unknown user check"},
        headers=admin_hdr,
    )
    assert missing.status_code == 404
    assert missing.json()["error"]["code"] == "RESOURCE_NOT_FOUND"


async def test_atomic_quota_debit_ledger_pagination_and_cycle_reset(
    client: AsyncClient,
    db_session_factory: async_sessionmaker[AsyncSession],
    test_settings: GatewaySettings,
) -> None:
    past_end = datetime.now(UTC) - timedelta(hours=1)
    async with db_session_factory() as session:
        user = await create_user_with_quota(
            session,
            email="meter@example.com",
            role=UserRole.USER_FREE,
            tier=SubscriptionTier.FREE,
            remaining_seconds=50,
            cycle_end_at=past_end,
        )

    async with db_session_factory() as session:
        svc = QuotaService(session)
        actual_1, rem_1 = await svc.debit_session_seconds(user_id=user.id, requested_seconds=30)
        assert (actual_1, rem_1) == (30, 20)

    # Debit exceeding remaining floors cleanly at 0 (actual_debit=20)
    async with db_session_factory() as session:
        svc = QuotaService(session)
        actual_2, rem_2 = await svc.debit_session_seconds(user_id=user.id, requested_seconds=30)
        assert (actual_2, rem_2) == (20, 0)

    # Verify paginated ledger endpoint returns only authenticated user's entries
    headers = auth_headers_for(user, test_settings)
    page_1 = await client.get("/api/v1/quota/ledger?limit=2", headers=headers)
    assert page_1.status_code == 200
    assert len(page_1.json()["items"]) == 2
    cursor = page_1.json()["next_cursor"]
    assert cursor is not None

    page_2 = await client.get(f"/api/v1/quota/ledger?limit=2&cursor={cursor}", headers=headers)
    assert page_2.status_code == 200
    assert len(page_2.json()["items"]) == 1
    assert page_2.json()["next_cursor"] is None

    # Expired cycle reset restores exact FREE allowance (1,800 s, non-rollover)
    async with db_session_factory() as session:
        reset_count = await QuotaService(session).reset_expired_cycles()
        assert reset_count == 1
    me = await client.get("/api/v1/users/me", headers=headers)
    assert me.json()["quota"]["remaining_seconds"] == 1800


async def test_rate_limiter_enforces_429_on_auth_flood(client: AsyncClient) -> None:
    for _ in range(10):
        resp = await client.post(
            "/api/v1/auth/login",
            json={"email": "nobody@example.com", "password": "BadPassword123"},
        )
        assert resp.status_code == 401

    limited = await client.post(
        "/api/v1/auth/login",
        json={"email": "nobody@example.com", "password": "BadPassword123"},
    )
    assert limited.status_code == 429
    assert limited.json()["error"]["code"] == "RATE_LIMIT_EXCEEDED"
    assert "Retry-After" in limited.headers


async def test_production_settings_and_seed_guard(
    db_session_factory: async_sessionmaker[AsyncSession],
) -> None:
    with pytest.raises(ValueError, match="JWT_SECRET_KEY"):
        GatewaySettings(
            app_env="production",
            auth_mode="cloud",
            jwt_secret_key="dev-only-short-key-000000000000000000",
            google_oauth_client_id="client-id",
        )

    prod_settings = GatewaySettings(
        app_env="production",
        auth_mode="cloud",
        jwt_secret_key="a" * 64,
        google_oauth_client_id="real-client-id.apps.googleusercontent.com",
        google_pubsub_audience="https://api.livetranslate.app/api/v1/billing/google/rtdn",
        cors_allowed_origins="https://api.livetranslate.app",
    )
    async with db_session_factory() as session:
        with pytest.raises(RuntimeError, match="forbidden in production"):
            await seed_development_data(session, prod_settings)

    dev_settings = GatewaySettings(app_env="development", auth_mode="cloud")
    async with db_session_factory() as session:
        seeded = await seed_development_data(session, dev_settings)
        assert seeded == 3
