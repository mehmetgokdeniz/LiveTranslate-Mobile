"""Integration tests for Auth lifecycle, rotating refresh reuse detection & account deletion."""

from httpx import AsyncClient


async def test_health_endpoint_reports_capabilities(client: AsyncClient) -> None:
    resp = await client.get("/health")
    assert resp.status_code == 200
    body = resp.json()
    assert body["status"] == "ok"
    assert body["mode"] == "cloud"
    assert body["asr_engine"] == "simulstreaming"
    assert body["hybrid_llm_available"] is True
    assert "X-Request-ID" in resp.headers


async def test_register_grants_1800s_and_rejects_duplicate_or_weak_password(
    client: AsyncClient,
) -> None:
    weak = await client.post(
        "/api/v1/auth/register",
        json={"email": "weak@example.com", "password": "password123", "display_name": "Weak"},
    )
    assert weak.status_code == 422
    assert weak.json()["error"]["code"] == "VALIDATION_ERROR"

    reg = await client.post(
        "/api/v1/auth/register",
        json={"email": "User@Example.com", "password": "SecurePassword99", "display_name": "Deniz"},
    )
    assert reg.status_code == 201
    data = reg.json()
    assert data["user"]["email"] == "user@example.com"
    assert data["user"]["role"] == "USER_FREE"
    assert data["user"]["subscription_tier"] == "FREE"
    assert data["user"]["quota"]["remaining_seconds"] == 1800
    assert data["user"]["quota"]["cycle_allowance_seconds"] == 1800

    dup = await client.post(
        "/api/v1/auth/register",
        json={"email": "USER@example.com", "password": "SecurePassword99", "display_name": "Dup"},
    )
    assert dup.status_code == 409
    assert dup.json()["error"]["code"] == "AUTH_EMAIL_ALREADY_EXISTS"


async def test_login_locks_account_after_five_failures(client: AsyncClient) -> None:
    await client.post(
        "/api/v1/auth/register",
        json={"email": "lockme@example.com", "password": "ValidPassword12", "display_name": "Lock"},
    )
    for _ in range(5):
        resp = await client.post(
            "/api/v1/auth/login",
            json={"email": "lockme@example.com", "password": "WrongPassword99"},
        )
        assert resp.status_code == 401
        assert resp.json()["error"]["code"] == "AUTH_INVALID_CREDENTIALS"

    locked = await client.post(
        "/api/v1/auth/login",
        json={"email": "lockme@example.com", "password": "ValidPassword12"},
    )
    assert locked.status_code == 423
    assert locked.json()["error"]["code"] == "AUTH_ACCOUNT_LOCKED"


async def test_google_signin_creates_and_reuses_account(client: AsyncClient) -> None:
    bad = await client.post(
        "/api/v1/auth/google",
        json={"google_id_token": "invalid-google-token-000000000"},
    )
    assert bad.status_code == 401
    assert bad.json()["error"]["code"] == "AUTH_GOOGLE_TOKEN_INVALID"

    first = await client.post(
        "/api/v1/auth/google",
        json={"google_id_token": "valid-google-token-alice-0001"},
    )
    assert first.status_code == 200
    uid = first.json()["user"]["id"]
    assert first.json()["user"]["quota"]["remaining_seconds"] == 1800

    second = await client.post(
        "/api/v1/auth/google",
        json={"google_id_token": "valid-google-token-alice-0001"},
    )
    assert second.status_code == 200
    assert second.json()["user"]["id"] == uid


async def test_refresh_rotation_and_reuse_detection_revokes_entire_family(
    client: AsyncClient,
) -> None:
    reg = await client.post(
        "/api/v1/auth/register",
        json={"email": "rotate@example.com", "password": "RotatePass1234", "display_name": "Rot"},
    )
    token_1 = reg.json()["refresh_token"]

    rotated = await client.post("/api/v1/auth/refresh", json={"refresh_token": token_1})
    assert rotated.status_code == 200
    token_2 = rotated.json()["refresh_token"]
    assert token_2 != token_1

    # Replaying revoked token_1 MUST trigger AUTH_TOKEN_REUSE_DETECTED and revoke token_2 as well
    reused = await client.post("/api/v1/auth/refresh", json={"refresh_token": token_1})
    assert reused.status_code == 401
    assert reused.json()["error"]["code"] == "AUTH_TOKEN_REUSE_DETECTED"

    # token_2 from the same compromised family must now also be invalidated
    after_compromise = await client.post("/api/v1/auth/refresh", json={"refresh_token": token_2})
    assert after_compromise.status_code == 401


async def test_logout_and_account_deletion_cascade(client: AsyncClient) -> None:
    reg = await client.post(
        "/api/v1/auth/register",
        json={"email": "delete@example.com", "password": "DeletePass1234", "display_name": "Del"},
    )
    access = reg.json()["access_token"]
    refresh = reg.json()["refresh_token"]
    headers = {"Authorization": f"Bearer {access}"}

    logout = await client.post(
        "/api/v1/auth/logout", json={"refresh_token": refresh}, headers=headers
    )
    assert logout.status_code == 204

    bad_del = await client.request(
        "DELETE", "/api/v1/users/me", json={"confirm_text": "NOPE"}, headers=headers
    )
    assert bad_del.status_code == 422

    deleted = await client.request(
        "DELETE", "/api/v1/users/me", json={"confirm_text": "DELETE"}, headers=headers
    )
    assert deleted.status_code == 204

    me_after = await client.get("/api/v1/users/me", headers=headers)
    assert me_after.status_code == 401
