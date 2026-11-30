"""Repository layer for user_quotas and append-only quota_ledger_entries."""

from datetime import datetime
from uuid import UUID

from sqlalchemy import desc, select
from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.db.models_auth import QuotaLedgerEntry, UserQuota


class QuotaRepository:
    """Data access strictly scoped by authenticated user_id with row-level locking."""

    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get_quota(self, user_id: UUID, *, for_update: bool = False) -> UserQuota | None:
        stmt = select(UserQuota).where(UserQuota.user_id == user_id)
        if for_update:
            stmt = stmt.with_for_update()
        result = await self._session.execute(stmt)
        return result.scalar_one_or_none()

    def add_quota(self, quota: UserQuota) -> None:
        self._session.add(quota)

    def append_ledger(self, entry: QuotaLedgerEntry) -> None:
        self._session.add(entry)

    async def list_ledger_page(
        self,
        *,
        user_id: UUID,
        limit: int,
        cursor_id: UUID | None = None,
    ) -> tuple[list[QuotaLedgerEntry], UUID | None]:
        stmt = (
            select(QuotaLedgerEntry)
            .where(QuotaLedgerEntry.user_id == user_id)
            .order_by(desc(QuotaLedgerEntry.created_at), desc(QuotaLedgerEntry.id))
        )
        if cursor_id is not None:
            cursor_row = await self._session.execute(
                select(QuotaLedgerEntry.created_at).where(
                    QuotaLedgerEntry.id == cursor_id,
                    QuotaLedgerEntry.user_id == user_id,
                )
            )
            cursor_ts = cursor_row.scalar_one_or_none()
            if cursor_ts is not None:
                stmt = stmt.where(
                    (QuotaLedgerEntry.created_at < cursor_ts)
                    | (
                        (QuotaLedgerEntry.created_at == cursor_ts)
                        & (QuotaLedgerEntry.id < cursor_id)
                    )
                )
        result = await self._session.execute(stmt.limit(limit + 1))
        rows = list(result.scalars().all())
        has_more = len(rows) > limit
        items = rows[:limit]
        next_cursor = items[-1].id if has_more and items else None
        return items, next_cursor

    async def find_expired_quotas(
        self, now_utc: datetime, batch_size: int = 500
    ) -> list[UserQuota]:
        stmt = (
            select(UserQuota)
            .where(UserQuota.cycle_end_at <= now_utc)
            .limit(batch_size)
            .with_for_update(skip_locked=True)
        )
        result = await self._session.execute(stmt)
        return list(result.scalars().all())
