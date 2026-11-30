"""Repository layer for Google Play subscriptions and idempotent billing ledger lookups."""

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.db.models_auth import QuotaLedgerEntry, Subscription


class BillingRepository:
    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def get_by_purchase_token(
        self, purchase_token: str, *, for_update: bool = False
    ) -> Subscription | None:
        stmt = select(Subscription).where(Subscription.purchase_token == purchase_token)
        if for_update:
            stmt = stmt.with_for_update()
        result = await self._session.execute(stmt)
        return result.scalar_one_or_none()

    def add_subscription(self, sub: Subscription) -> None:
        self._session.add(sub)

    async def ledger_exists_by_idempotency_key(self, key: str) -> bool:
        stmt = select(QuotaLedgerEntry.id).where(QuotaLedgerEntry.idempotency_key == key).limit(1)
        result = await self._session.execute(stmt)
        return result.scalar_one_or_none() is not None
