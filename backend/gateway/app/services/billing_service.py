"""Google Play Billing purchase verification ACID transactional service."""

from datetime import UTC, datetime
from uuid import UUID

from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.core.errors import AppDomainError
from gateway.app.db.models_auth import QuotaLedgerEntry, Subscription
from gateway.app.repositories.billing_repo import BillingRepository
from gateway.app.repositories.quota_repo import QuotaRepository
from gateway.app.repositories.user_repo import UserRepository
from gateway.app.schemas.billing import (
    GoogleVerifyPurchaseRequest,
    GoogleVerifyPurchaseResponse,
)
from gateway.app.services.google_play_client import (
    GooglePlayVerifier,
    VerifiedPlaySubscription,
)
from livetranslate_shared.enums import (
    QuotaLedgerReason,
    SubscriptionStatus,
    SubscriptionTier,
    UserRole,
)
from livetranslate_shared.quota_math import (
    PRO_CYCLE_ALLOWANCE_SECONDS,
    compute_upgrade_bonus,
)


class BillingService:
    """Authoritative server-side Google Play receipt verification & PRO upgrade."""

    def __init__(
        self,
        *,
        session: AsyncSession,
        play_verifier: GooglePlayVerifier,
    ) -> None:
        self._session = session
        self._play = play_verifier
        self._users = UserRepository(session)
        self._quotas = QuotaRepository(session)
        self._billing = BillingRepository(session)

    async def verify_and_activate(
        self, *, user_id: UUID, payload: GoogleVerifyPurchaseRequest
    ) -> GoogleVerifyPurchaseResponse:
        verified = await self._play.verify_subscription(
            package_name=payload.package_name,
            product_id=payload.product_id,
            purchase_token=payload.purchase_token,
        )
        if verified.status not in (SubscriptionStatus.ACTIVE, SubscriptionStatus.GRACE_PERIOD):
            raise AppDomainError(
                code="BILLING_PURCHASE_INVALID",
                message="We could not verify your Google Play purchase.",
                status_code=400,
            )

        now = datetime.now(UTC)
        idempotency_key = f"upgrade:{payload.purchase_token}:{int(verified.expires_at.timestamp())}"

        async with self._session.begin():
            existing_sub = await self._billing.get_by_purchase_token(
                payload.purchase_token, for_update=True
            )
            if existing_sub is not None and existing_sub.user_id != user_id:
                raise AppDomainError(
                    code="BILLING_TOKEN_ALREADY_BOUND",
                    message="This Google Play subscription is already linked to another account.",
                    status_code=409,
                )

            user = await self._users.get_by_id(user_id)
            quota = await self._quotas.get_quota(user_id, for_update=True)
            if user is None or quota is None:
                raise AppDomainError("AUTH_UNAUTHORIZED", "Account not found.", 401)

            self._upsert_subscription(existing_sub, user_id, verified, now)
            already_credited = await self._billing.ledger_exists_by_idempotency_key(idempotency_key)
            upgrade_bonus = (
                0 if already_credited else compute_upgrade_bonus(quota.remaining_seconds)
            )

            user.role = UserRole.USER_PRO
            user.subscription_tier = SubscriptionTier.PRO
            user.updated_at = now

            quota.remaining_seconds += upgrade_bonus
            quota.cycle_allowance_seconds = PRO_CYCLE_ALLOWANCE_SECONDS
            quota.cycle_end_at = verified.expires_at
            quota.updated_at = now

            if upgrade_bonus > 0:
                self._quotas.append_ledger(
                    QuotaLedgerEntry(
                        user_id=user_id,
                        delta_seconds=upgrade_bonus,
                        balance_after_seconds=quota.remaining_seconds,
                        reason=QuotaLedgerReason.UPGRADE_BONUS,
                        idempotency_key=idempotency_key,
                        note=f"Google Play upgrade ({verified.product_id})",
                        created_at=now,
                    )
                )

            return GoogleVerifyPurchaseResponse(
                subscription_tier=SubscriptionTier.PRO,
                expires_at=verified.expires_at,
                remaining_seconds=quota.remaining_seconds,
                upgrade_bonus_seconds=upgrade_bonus,
            )

    def _upsert_subscription(
        self,
        existing: Subscription | None,
        user_id: UUID,
        verified: VerifiedPlaySubscription,
        now: datetime,
    ) -> None:
        if existing is None:
            self._billing.add_subscription(
                Subscription(
                    user_id=user_id,
                    provider="GOOGLE_PLAY",
                    product_id=verified.product_id,
                    purchase_token=verified.purchase_token,
                    status=verified.status,
                    starts_at=verified.starts_at,
                    expires_at=verified.expires_at,
                    updated_at=now,
                )
            )
        else:
            existing.product_id = verified.product_id
            existing.status = verified.status
            existing.expires_at = verified.expires_at
            existing.updated_at = now
