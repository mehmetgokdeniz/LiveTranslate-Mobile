"""Refresh token rotation, reuse-family revocation, logout & account deletion (ACID)."""

from datetime import UTC, datetime, timedelta
from uuid import UUID, uuid4

from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.core.config import GatewaySettings
from gateway.app.core.errors import AppDomainError
from gateway.app.core.security import (
    create_access_token,
    generate_refresh_token,
    hash_refresh_token,
)
from gateway.app.db.models_auth import RefreshToken, User
from gateway.app.repositories.user_repo import UserRepository
from gateway.app.schemas.auth import RefreshTokensResponse
from gateway.app.services.profile_mapper import ensure_utc


class TokenLifecycleService:
    """Manages refresh token rotation, family reuse detection, logout, and account cascade."""

    def __init__(self, session: AsyncSession, settings: GatewaySettings) -> None:
        self._session = session
        self._settings = settings
        self._users = UserRepository(session)

    async def rotate_refresh_token(self, *, raw_refresh_token: str) -> RefreshTokensResponse:
        now = datetime.now(UTC)
        token_hash = hash_refresh_token(raw_refresh_token)
        reuse_detected = False
        rotated_user: User | None = None
        new_raw = ""

        async with self._session.begin():
            token_row = await self._users.get_refresh_token_by_hash(token_hash)
            if token_row is None:
                raise AppDomainError("AUTH_TOKEN_REVOKED", "Session has been signed out.", 401)
            if token_row.is_revoked:
                await self._users.revoke_token_family(token_row.user_id, token_row.family_id)
                reuse_detected = True
            elif ensure_utc(token_row.expires_at) <= now:
                token_row.is_revoked = True
                raise AppDomainError(
                    "AUTH_TOKEN_EXPIRED", "Session expired. Please sign in again.", 401
                )
            else:
                user = await self._users.get_by_id(token_row.user_id)
                if user is None:
                    raise AppDomainError("AUTH_UNAUTHORIZED", "Account no longer exists.", 401)
                token_row.is_revoked = True
                new_raw, new_hash = generate_refresh_token()
                self._users.add(
                    RefreshToken(
                        user_id=user.id,
                        family_id=token_row.family_id,
                        token_hash=new_hash,
                        expires_at=now + timedelta(seconds=self._settings.jwt_refresh_ttl_seconds),
                        created_at=now,
                    )
                )
                rotated_user = user

        if reuse_detected:
            raise AppDomainError(
                "AUTH_TOKEN_REUSE_DETECTED",
                "Security alert: session invalidated. Please sign in again.",
                401,
            )
        if rotated_user is None:
            raise AppDomainError("AUTH_UNAUTHORIZED", "Account no longer exists.", 401)

        access_token = create_access_token(
            user_id=rotated_user.id,
            role=rotated_user.role,
            tier=rotated_user.subscription_tier,
            settings=self._settings,
        )
        return RefreshTokensResponse(
            access_token=access_token,
            refresh_token=new_raw,
            expires_in=self._settings.jwt_access_ttl_seconds,
        )

    async def logout(self, *, user_id: UUID, raw_refresh_token: str) -> None:
        token_hash = hash_refresh_token(raw_refresh_token)
        async with self._session.begin():
            token_row = await self._users.get_refresh_token_by_hash(token_hash)
            if token_row is not None and token_row.user_id == user_id:
                await self._users.revoke_token_family(user_id, token_row.family_id)

    async def delete_account(self, *, user_id: UUID) -> None:
        async with self._session.begin():
            user = await self._users.get_by_id(user_id)
            if user is None:
                raise AppDomainError(
                    "RESOURCE_NOT_FOUND", "The requested item could not be found.", 404
                )
            await self._users.revoke_all_user_tokens(user_id)
            await self._users.delete_user(user)


def create_refresh_row(
    *, user_id: UUID, now: datetime, ttl_seconds: int, family_id: UUID | None = None
) -> tuple[str, RefreshToken]:
    """Build a fresh CSPRNG refresh token and its SHA-256 hashed ORM row."""
    raw_refresh, refresh_hash = generate_refresh_token()
    row = RefreshToken(
        user_id=user_id,
        family_id=family_id or uuid4(),
        token_hash=refresh_hash,
        expires_at=now + timedelta(seconds=ttl_seconds),
        created_at=now,
    )
    return raw_refresh, row
