"""Registration, email login (with 5-fail lockout), and Google Sign-In ACID service."""

from datetime import UTC, datetime, timedelta
from uuid import UUID, uuid4

from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.core.config import GatewaySettings
from gateway.app.core.errors import AppDomainError
from gateway.app.core.security import (
    GoogleTokenVerifier,
    create_access_token,
    hash_password,
    validate_password_policy,
    verify_password,
)
from gateway.app.db.models_auth import QuotaLedgerEntry, User, UserQuota
from gateway.app.repositories.quota_repo import QuotaRepository
from gateway.app.repositories.user_repo import UserRepository
from gateway.app.schemas.auth import AuthTokensResponse
from gateway.app.services.profile_mapper import build_user_profile, ensure_utc
from gateway.app.services.token_service import create_refresh_row
from livetranslate_shared.enums import QuotaLedgerReason, SubscriptionTier, UserRole
from livetranslate_shared.quota_math import FREE_CYCLE_ALLOWANCE_SECONDS

MAX_FAILED_LOGINS = 5
LOCKOUT_MINUTES = 15
CYCLE_DAYS = 30


class AuthService:
    """Orchestrates Cloud sign-up, password login, and Google Sign-In inside ACID transactions."""

    def __init__(
        self,
        session: AsyncSession,
        settings: GatewaySettings,
        google_verifier: GoogleTokenVerifier,
    ) -> None:
        self._session = session
        self._settings = settings
        self._google_verifier = google_verifier
        self._users = UserRepository(session)
        self._quotas = QuotaRepository(session)

    def _provision_initial_quota(self, user_id: UUID, now: datetime) -> UserQuota:
        quota = UserQuota(
            user_id=user_id,
            remaining_seconds=FREE_CYCLE_ALLOWANCE_SECONDS,
            cycle_allowance_seconds=FREE_CYCLE_ALLOWANCE_SECONDS,
            cycle_start_at=now,
            cycle_end_at=now + timedelta(days=CYCLE_DAYS),
            updated_at=now,
        )
        self._quotas.add_quota(quota)
        self._quotas.append_ledger(
            QuotaLedgerEntry(
                user_id=user_id,
                delta_seconds=FREE_CYCLE_ALLOWANCE_SECONDS,
                balance_after_seconds=FREE_CYCLE_ALLOWANCE_SECONDS,
                reason=QuotaLedgerReason.CYCLE_GRANT,
                note="Initial FREE cycle grant",
                created_at=now,
            )
        )
        return quota

    def _build_tokens_response(
        self, user: User, quota: UserQuota, raw_refresh: str
    ) -> AuthTokensResponse:
        access_token = create_access_token(
            user_id=user.id, role=user.role, tier=user.subscription_tier, settings=self._settings
        )
        return AuthTokensResponse(
            access_token=access_token,
            refresh_token=raw_refresh,
            expires_in=self._settings.jwt_access_ttl_seconds,
            user=build_user_profile(user, quota),
        )

    async def register_email(
        self, *, email: str, password: str, display_name: str
    ) -> AuthTokensResponse:
        validate_password_policy(password)
        normalized_email = email.strip().lower()
        now = datetime.now(UTC)

        async with self._session.begin():
            if await self._users.get_by_email_ci(normalized_email) is not None:
                raise AppDomainError(
                    "AUTH_EMAIL_ALREADY_EXISTS", "An account with this email already exists.", 409
                )
            user = User(
                id=uuid4(),
                email=normalized_email,
                password_hash=hash_password(password),
                display_name=display_name.strip(),
                role=UserRole.USER_FREE,
                subscription_tier=SubscriptionTier.FREE,
                created_at=now,
                updated_at=now,
            )
            self._users.add(user)
            await self._session.flush()
            quota = self._provision_initial_quota(user.id, now)
            raw_refresh, token_row = create_refresh_row(
                user_id=user.id, now=now, ttl_seconds=self._settings.jwt_refresh_ttl_seconds
            )
            self._users.add(token_row)

        return self._build_tokens_response(user, quota, raw_refresh)

    async def login_email(self, *, email: str, password: str) -> AuthTokensResponse:
        now = datetime.now(UTC)
        invalid_password = False
        matched_quota: UserQuota | None = None
        raw_refresh = ""

        async with self._session.begin():
            user = await self._users.get_by_email_ci(email.strip().lower())
            if user is None or user.password_hash is None:
                raise AppDomainError("AUTH_INVALID_CREDENTIALS", "Invalid email or password.", 401)
            if user.locked_until is not None and ensure_utc(user.locked_until) > now:
                raise AppDomainError(
                    "AUTH_ACCOUNT_LOCKED",
                    "Too many failed sign-in attempts. Please wait 15 minutes.",
                    423,
                )
            if not verify_password(user.password_hash, password):
                user.failed_login_attempts += 1
                if user.failed_login_attempts >= MAX_FAILED_LOGINS:
                    user.locked_until = now + timedelta(minutes=LOCKOUT_MINUTES)
                invalid_password = True
            else:
                user.failed_login_attempts = 0
                user.locked_until = None
                quota = await self._quotas.get_quota(user.id)
                if quota is None:
                    raise AppDomainError("INTERNAL_SERVER_ERROR", "Missing user quota state.", 500)
                matched_quota = quota
                raw_refresh, token_row = create_refresh_row(
                    user_id=user.id, now=now, ttl_seconds=self._settings.jwt_refresh_ttl_seconds
                )
                self._users.add(token_row)

        if invalid_password or matched_quota is None:
            raise AppDomainError("AUTH_INVALID_CREDENTIALS", "Invalid email or password.", 401)
        return self._build_tokens_response(user, matched_quota, raw_refresh)

    async def authenticate_google(self, *, google_id_token: str) -> AuthTokensResponse:
        identity = await self._google_verifier.verify_id_token(google_id_token)
        now = datetime.now(UTC)

        async with self._session.begin():
            user = await self._users.get_by_google_sub(identity.google_sub)
            if user is None:
                user = await self._users.get_by_email_ci(identity.email)
                if user is not None:
                    user.google_sub = identity.google_sub
            if user is None:
                user = User(
                    id=uuid4(),
                    email=identity.email,
                    google_sub=identity.google_sub,
                    display_name=identity.display_name,
                    role=UserRole.USER_FREE,
                    subscription_tier=SubscriptionTier.FREE,
                    created_at=now,
                    updated_at=now,
                )
                self._users.add(user)
                await self._session.flush()
                quota = self._provision_initial_quota(user.id, now)
            else:
                quota_row = await self._quotas.get_quota(user.id)
                if quota_row is None:
                    raise AppDomainError("INTERNAL_SERVER_ERROR", "Missing user quota state.", 500)
                quota = quota_row
            raw_refresh, token_row = create_refresh_row(
                user_id=user.id, now=now, ttl_seconds=self._settings.jwt_refresh_ttl_seconds
            )
            self._users.add(token_row)

        return self._build_tokens_response(user, quota, raw_refresh)
