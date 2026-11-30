"""Integration tests for Google Play Billing, RTDN webhooks, Glossaries & LWW Cloud Sync."""

import base64
import json
from datetime import UTC, datetime, timedelta
from uuid import uuid4

from httpx import AsyncClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from gateway.app.core.config import GatewaySettings
from gateway.app.services.google_play_client import VerifiedPlaySubscription
from livetranslate_shared.enums import SubscriptionStatus, SubscriptionTier, UserRole
from tests.factories import (
    FakeGooglePlayVerifier,
    FakePubSubOidcVerifier,
    auth_headers_for,
    create_user_with_quota,
)


def _rtdn_envelope(message_id: str, notif_type: int, purchase_token: str) -> dict[str, object]:
    payload = {
        "subscriptionNotification": {
            "notificationType": notif_type,
            "purchaseToken": purchase_token,
            "subscriptionId": "livetranslate_pro_monthly",
        }
    }
    encoded = base64.b64encode(json.dumps(payload).encode("utf-8")).decode("ascii")
    return {"message": {"data": encoded, "messageId": message_id}}


async def test_google_play_verify_upgrade_idempotent_and_duplicate_token_409(
    client: AsyncClient,
    db_session_factory: async_sessionmaker[AsyncSession],
    test_settings: GatewaySettings,
) -> None:
    async with db_session_factory() as session:
        alice = await create_user_with_quota(
            session, email="alice.bill@example.com", remaining_seconds=450
        )
        bob = await create_user_with_quota(session, email="bob.bill@example.com")

    req = {
        "product_id": "livetranslate_pro_monthly",
        "purchase_token": "play-token-pro-valid-0001",
        "package_name": "com.livetranslate.mobile",
    }
    resp = await client.post(
        "/api/v1/billing/google/verify", json=req, headers=auth_headers_for(alice, test_settings)
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["subscription_tier"] == "PRO"
    assert body["upgrade_bonus_seconds"] == 35_550
    assert body["remaining_seconds"] == 36_000

    # Idempotent replay yields zero additional bonus
    replay = await client.post(
        "/api/v1/billing/google/verify", json=req, headers=auth_headers_for(alice, test_settings)
    )
    assert replay.status_code == 200
    assert replay.json()["upgrade_bonus_seconds"] == 0
    assert replay.json()["remaining_seconds"] == 36_000

    # Different user presenting same purchase_token gets 409 BILLING_TOKEN_ALREADY_BOUND
    conflict = await client.post(
        "/api/v1/billing/google/verify", json=req, headers=auth_headers_for(bob, test_settings)
    )
    assert conflict.status_code == 409
    assert conflict.json()["error"]["code"] == "BILLING_TOKEN_ALREADY_BOUND"

    # Expired token rejected with 400 BILLING_PURCHASE_INVALID
    bad = await client.post(
        "/api/v1/billing/google/verify",
        json={**req, "purchase_token": "play-token-expired-0002"},
        headers=auth_headers_for(bob, test_settings),
    )
    assert bad.status_code == 400
    assert bad.json()["error"]["code"] == "BILLING_PURCHASE_INVALID"


async def test_rtdn_webhook_oidc_renewal_grace_and_revoke(
    client: AsyncClient,
    db_session_factory: async_sessionmaker[AsyncSession],
    test_settings: GatewaySettings,
    fake_play_verifier: FakeGooglePlayVerifier,
) -> None:
    async with db_session_factory() as session:
        alice = await create_user_with_quota(session, email="rtdn.alice@example.com")

    headers = auth_headers_for(alice, test_settings)
    await client.post(
        "/api/v1/billing/google/verify",
        json={
            "product_id": "livetranslate_pro_monthly",
            "purchase_token": "play-token-pro-valid-0001",
            "package_name": "com.livetranslate.mobile",
        },
        headers=headers,
    )
    await client.patch(
        "/api/v1/users/me/preferences", json={"cloud_sync_enabled": True}, headers=headers
    )

    # Bad OIDC token -> 401 AUTH_WEBHOOK_SIGNATURE_INVALID
    bad_rtdn = await client.post(
        "/api/v1/billing/google/rtdn",
        json=_rtdn_envelope("msg-0", 2, "play-token-pro-valid-0001"),
        headers={"Authorization": "Bearer forged"},
    )
    assert bad_rtdn.status_code == 401
    assert bad_rtdn.json()["error"]["code"] == "AUTH_WEBHOOK_SIGNATURE_INVALID"

    # Grace period keeps PRO active
    now = datetime.now(UTC)
    fake_play_verifier.subscriptions["play-token-pro-valid-0001"] = VerifiedPlaySubscription(
        product_id="livetranslate_pro_monthly",
        purchase_token="play-token-pro-valid-0001",
        status=SubscriptionStatus.GRACE_PERIOD,
        starts_at=now,
        expires_at=now + timedelta(days=3),
    )
    grace_resp = await client.post(
        "/api/v1/billing/google/rtdn",
        json=_rtdn_envelope("msg-grace", 6, "play-token-pro-valid-0001"),
        headers={"Authorization": FakePubSubOidcVerifier.VALID_TOKEN},
    )
    assert grace_resp.status_code == 204
    me_grace = await client.get("/api/v1/users/me", headers=headers)
    assert me_grace.json()["subscription_tier"] == "PRO"

    # Revoke downgrades to FREE, disables cloud_sync_enabled, caps quota <= 1800
    fake_play_verifier.subscriptions["play-token-pro-valid-0001"] = VerifiedPlaySubscription(
        product_id="livetranslate_pro_monthly",
        purchase_token="play-token-pro-valid-0001",
        status=SubscriptionStatus.REVOKED,
        starts_at=now,
        expires_at=now,
    )
    revoke_resp = await client.post(
        "/api/v1/billing/google/rtdn",
        json=_rtdn_envelope("msg-revoke", 12, "play-token-pro-valid-0001"),
        headers={"Authorization": FakePubSubOidcVerifier.VALID_TOKEN},
    )
    assert revoke_resp.status_code == 204
    me_after = (await client.get("/api/v1/users/me", headers=headers)).json()
    assert me_after["subscription_tier"] == "FREE"
    assert me_after["cloud_sync_enabled"] is False
    assert me_after["quota"]["remaining_seconds"] <= 1_800


async def test_free_tier_sync_blocked_and_pro_lww_sync_and_glossary_anti_idor(
    client: AsyncClient,
    db_session_factory: async_sessionmaker[AsyncSession],
    test_settings: GatewaySettings,
) -> None:
    async with db_session_factory() as session:
        free_user = await create_user_with_quota(session, email="free.sync@example.com")
        pro_a = await create_user_with_quota(
            session, email="pro.a@example.com", role=UserRole.USER_PRO, tier=SubscriptionTier.PRO
        )
        pro_b = await create_user_with_quota(
            session, email="pro.b@example.com", role=UserRole.USER_PRO, tier=SubscriptionTier.PRO
        )

    # FREE user gets 403 AUTH_FORBIDDEN_TIER on glossaries & sync
    free_hdr = auth_headers_for(free_user, test_settings)
    assert (await client.get("/api/v1/glossaries", headers=free_hdr)).status_code == 403
    sync_free = await client.post("/api/v1/sync/pull", json={"limit": 50}, headers=free_hdr)
    assert sync_free.status_code == 403
    assert sync_free.json()["error"]["code"] == "AUTH_FORBIDDEN_TIER"

    # PRO user with cloud_sync_enabled=false gets 403 SYNC_DISABLED
    pro_a_hdr = auth_headers_for(pro_a, test_settings)
    pro_b_hdr = auth_headers_for(pro_b, test_settings)
    disabled = await client.post("/api/v1/sync/pull", json={"limit": 50}, headers=pro_a_hdr)
    assert disabled.status_code == 403
    assert disabled.json()["error"]["code"] == "SYNC_DISABLED"

    # Enable sync for pro_a
    await client.patch(
        "/api/v1/users/me/preferences", json={"cloud_sync_enabled": True}, headers=pro_a_hdr
    )

    # Glossary upsert + Anti-IDOR 404 masking
    gid = str(uuid4())
    t1 = datetime.now(UTC)
    put_resp = await client.put(
        f"/api/v1/glossaries/{gid}",
        json={
            "name": "Distributed Systems",
            "source_lang": "en",
            "target_lang": "tr",
            "terms": [{"source_term": "sharding", "target_term": "parcalama"}],
            "updated_at": t1.isoformat(),
        },
        headers=pro_a_hdr,
    )
    assert put_resp.status_code == 200
    cross_del = await client.delete(f"/api/v1/glossaries/{gid}", headers=pro_b_hdr)
    assert cross_del.status_code == 404
    assert cross_del.json()["error"]["code"] == "RESOURCE_NOT_FOUND"

    # LWW Push: initial vocabulary accepted, stale timestamp produces conflict without overwrite
    vid = str(uuid4())
    t_new = t1 + timedelta(seconds=30)
    t_old = t1 - timedelta(seconds=30)
    push1 = await client.post(
        "/api/v1/sync/push",
        json={
            "vocabulary": [
                {
                    "id": vid,
                    "term": "latency",
                    "translation": "gecikme",
                    "source_lang": "en",
                    "target_lang": "tr",
                    "created_at": t1.isoformat(),
                    "updated_at": t_new.isoformat(),
                }
            ]
        },
        headers=pro_a_hdr,
    )
    assert push1.status_code == 200
    assert vid in push1.json()["accepted_ids"]
    assert push1.json()["conflicts"] == []

    push_stale = await client.post(
        "/api/v1/sync/push",
        json={
            "vocabulary": [
                {
                    "id": vid,
                    "term": "latency",
                    "translation": "STALE_OVERWRITE",
                    "source_lang": "en",
                    "target_lang": "tr",
                    "created_at": t1.isoformat(),
                    "updated_at": t_old.isoformat(),
                }
            ]
        },
        headers=pro_a_hdr,
    )
    assert push_stale.status_code == 200
    assert push_stale.json()["accepted_ids"] == []
    assert push_stale.json()["conflicts"][0]["entity_id"] == vid

    # Pull confirms server kept newer translation
    pull = await client.post("/api/v1/sync/pull", json={"limit": 50}, headers=pro_a_hdr)
    assert pull.status_code == 200
    assert pull.json()["vocabulary"][0]["translation"] == "gecikme"
    assert len(pull.json()["glossaries"]) == 1
