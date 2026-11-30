"""Quota metering, profile preferences, and monthly reset ACID services."""

from datetime import UTC, datetime, timedelta
from uuid import UUID

from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.core.errors import AppDomainError
from gateway.app.db.models_auth import QuotaLedgerEntry, UserQuota
from gateway.app.repositories.quota_repo import QuotaRepository
from gateway.app.repositories.user_repo import UserRepository
from gateway.app.schemas.auth import (
    AdminQuotaAdjustmentResponse,
    QuotaLedgerEntryDto,
    QuotaLedgerPageResponse,
    UserProfileDto,
)
from gateway.app.services.profile_mapper import build_user_profile, ensure_utc
from livetranslate_shared.enums import QuotaLedgerReason, SubscriptionTier
from livetranslate_shared.quota_math import (
    FREE_CYCLE_ALLOWANCE_SECONDS,
    PRO_CYCLE_ALLOWANCE_SECONDS,
    compute_actual_debit,
)


class QuotaService:
    """Authoritative server-side integer speech-active quota & user profile operations."""

    def __init__(self, session: AsyncSession) -> None:
        self._session = session
        self._users = UserRepository(session)
        self._quotas = QuotaRepository(session)

    async def get_profile(self, *, user_id: UUID) -> UserProfileDto:
        user = await self._users.get_by_id(user_id)
        quota = await self._quotas.get_quota(user_id)
        if user is None or quota is None:
            raise AppDomainError("AUTH_UNAUTHORIZED", "Account not found.", 401)
        return build_user_profile(user, quota)

    async def update_preferences(
        self,
        *,
        user_id: UUID,
        display_name: str | None,
        cloud_sync_enabled: bool | None,
    ) -> UserProfileDto:
        async with self._session.begin():
            user = await self._users.get_by_id(user_id)
            quota = await self._quotas.get_quota(user_id)
            if user is None or quota is None:
                raise AppDomainError("AUTH_UNAUTHORIZED", "Account not found.", 401)
            if cloud_sync_enabled is True and user.subscription_tier != SubscriptionTier.PRO:
                raise AppDomainError(
                    code="AUTH_FORBIDDEN_TIER",
                    message="This feature requires a Pro subscription.",
                    status_code=403,
                )
            if display_name is not None:
                user.display_name = display_name.strip()
            if cloud_sync_enabled is not None:
                user.cloud_sync_enabled = cloud_sync_enabled
            user.updated_at = datetime.now(UTC)
            return build_user_profile(user, quota)

    async def list_ledger(
        self, *, user_id: UUID, limit: int, cursor: UUID | None
    ) -> QuotaLedgerPageResponse:
        rows, next_cursor = await self._quotas.list_ledger_page(
            user_id=user_id, limit=limit, cursor_id=cursor
        )
        items = [
            QuotaLedgerEntryDto(
                id=row.id,
                session_id=row.session_id,
                delta_seconds=row.delta_seconds,
                balance_after_seconds=row.balance_after_seconds,
                reason=row.reason,
                note=row.note,
                created_at=ensure_utc(row.created_at),
            )
            for row in rows
        ]
        return QuotaLedgerPageResponse(items=items, next_cursor=next_cursor)

    async def debit_session_seconds(
        self,
        *,
        user_id: UUID,
        requested_seconds: int,
        session_id: UUID | None = None,
        idempotency_key: str | None = None,
    ) -> tuple[int, int]:
        """Atomically debit speech-active seconds using FOR UPDATE + immutable ledger entry."""
        if requested_seconds <= 0:
            quota = await self._quotas.get_quota(user_id)
            return 0, quota.remaining_seconds if quota is not None else 0

        now = datetime.now(UTC)
        async with self._session.begin():
            quota = await self._quotas.get_quota(user_id, for_update=True)
            if quota is None:
                raise AppDomainError("RESOURCE_NOT_FOUND", "User quota not found.", 404)
            actual_debit, new_balance = compute_actual_debit(
                quota.remaining_seconds, requested_seconds
            )
            quota.remaining_seconds = new_balance
            quota.updated_at = now
            if actual_debit > 0:
                self._quotas.append_ledger(
                    QuotaLedgerEntry(
                        user_id=user_id,
                        session_id=session_id,
                        delta_seconds=-actual_debit,
                        balance_after_seconds=new_balance,
                        reason=QuotaLedgerReason.SESSION_DEBIT,
                        idempotency_key=idempotency_key,
                        created_at=now,
                    )
                )
            return actual_debit, new_balance

    async def admin_adjust_quota(
        self, *, target_user_id: UUID, delta_seconds: int, reason_note: str
    ) -> AdminQuotaAdjustmentResponse:
        now = datetime.now(UTC)
        async with self._session.begin():
            quota = await self._quotas.get_quota(target_user_id, for_update=True)
            if quota is None:
                raise AppDomainError(
                    "RESOURCE_NOT_FOUND", "The requested item could not be found.", 404
                )
            new_balance = max(0, quota.remaining_seconds + delta_seconds)
            applied_delta = new_balance - quota.remaining_seconds
            quota.remaining_seconds = new_balance
            quota.updated_at = now
            entry = QuotaLedgerEntry(
                user_id=target_user_id,
                delta_seconds=applied_delta,
                balance_after_seconds=new_balance,
                reason=QuotaLedgerReason.ADMIN_ADJUSTMENT,
                note=reason_note.strip(),
                created_at=now,
            )
            self._quotas.append_ledger(entry)
            await self._session.flush()
            return AdminQuotaAdjustmentResponse(
                user_id=target_user_id,
                new_balance_seconds=new_balance,
                ledger_entry_id=entry.id,
            )

    async def reset_expired_cycles(self, *, now_utc: datetime | None = None) -> int:
        """Reset expired 30-day cycles to exact tier allowance (non-rollover invariant)."""
        now = now_utc or datetime.now(UTC)
        reset_count = 0
        async with self._session.begin():
            expired: list[UserQuota] = await self._quotas.find_expired_quotas(now)
            for quota in expired:
                user = await self._users.get_by_id(quota.user_id)
                if user is None:
                    continue
                allowance = (
                    PRO_CYCLE_ALLOWANCE_SECONDS
                    if user.subscription_tier == SubscriptionTier.PRO
                    else FREE_CYCLE_ALLOWANCE_SECONDS
                )
                quota.remaining_seconds = allowance
                quota.cycle_allowance_seconds = allowance
                quota.cycle_start_at = now
                quota.cycle_end_at = now + timedelta(days=30)
                quota.updated_at = now
                self._quotas.append_ledger(
                    QuotaLedgerEntry(
                        user_id=user.id,
                        delta_seconds=allowance,
                        balance_after_seconds=allowance,
                        reason=QuotaLedgerReason.CYCLE_GRANT,
                        note=f"Cycle reset ({user.subscription_tier.value})",
                        created_at=now,
                    )
                )
                reset_count += 1
        return reset_count
