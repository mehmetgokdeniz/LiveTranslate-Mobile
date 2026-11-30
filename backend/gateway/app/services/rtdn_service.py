"""Google Play Pub/Sub RTDN webhook idempotent processor."""

import base64
import json
from datetime import UTC, datetime

from redis.asyncio import Redis
from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.core.config import GatewaySettings
from gateway.app.db.models_auth import QuotaLedgerEntry
from gateway.app.repositories.billing_repo import BillingRepository
from gateway.app.repositories.quota_repo import QuotaRepository
from gateway.app.repositories.user_repo import UserRepository
from gateway.app.schemas.billing import PubSubPushEnvelope
from gateway.app.services.google_play_client import (
    GooglePlayVerifier,
    PubSubOidcVerifier,
    VerifiedPlaySubscription,
)
from livetranslate_shared.enums import (
    QuotaLedgerReason,
    SubscriptionStatus,
    SubscriptionTier,
    UserRole,
)
from livetranslate_shared.quota_math import (
    FREE_CYCLE_ALLOWANCE_SECONDS,
    PRO_CYCLE_ALLOWANCE_SECONDS,
)

RTDN_RENEWED = 2
RTDN_ON_HOLD = 5
RTDN_IN_GRACE_PERIOD = 6
RTDN_REVOKED = 12
RTDN_EXPIRED = 13
RTDN_DEDUP_TTL_SECONDS = 7 * 24 * 3600


class RtdnService:
    """Processes Google Play Real-Time Developer Notifications atomically and idempotently."""

    def __init__(
        self,
        *,
        session: AsyncSession,
        redis: Redis,
        settings: GatewaySettings,
        play_verifier: GooglePlayVerifier,
        pubsub_verifier: PubSubOidcVerifier,
    ) -> None:
        self._session = session
        self._redis = redis
        self._settings = settings
        self._play = play_verifier
        self._pubsub = pubsub_verifier
        self._users = UserRepository(session)
        self._quotas = QuotaRepository(session)
        self._billing = BillingRepository(session)

    async def process_rtdn(
        self, *, envelope: PubSubPushEnvelope, authorization_header: str | None
    ) -> None:
        await self._pubsub.verify_bearer_jwt(
            authorization_header, expected_audience=self._settings.google_pubsub_audience
        )
        dedup_key = f"rtdn:msg:{envelope.message.message_id}"
        was_set = await self._redis.set(dedup_key, "1", ex=RTDN_DEDUP_TTL_SECONDS, nx=True)
        if not was_set:
            return

        rtdn_data = self._decode_pubsub_data(envelope.message.data)
        sub_notif = rtdn_data.get("subscriptionNotification")
        if not isinstance(sub_notif, dict):
            return
        purchase_token = str(sub_notif.get("purchaseToken", ""))
        product_id = str(sub_notif.get("subscriptionId", ""))
        notif_type = int(sub_notif.get("notificationType", 0))
        if not purchase_token:
            return

        verified = await self._play.verify_subscription(
            package_name=self._settings.google_play_package_name,
            product_id=product_id or "livetranslate_pro_monthly",
            purchase_token=purchase_token,
        )
        await self._apply_state(purchase_token, notif_type, verified)

    async def _apply_state(
        self, purchase_token: str, notif_type: int, verified: VerifiedPlaySubscription
    ) -> None:
        now = datetime.now(UTC)
        async with self._session.begin():
            sub = await self._billing.get_by_purchase_token(purchase_token, for_update=True)
            if sub is None:
                return
            user = await self._users.get_by_id(sub.user_id)
            quota = await self._quotas.get_quota(sub.user_id, for_update=True)
            if user is None or quota is None:
                return

            sub.status = verified.status
            sub.expires_at = verified.expires_at
            sub.updated_at = now

            if notif_type in (RTDN_REVOKED, RTDN_EXPIRED, RTDN_ON_HOLD) or verified.status in (
                SubscriptionStatus.REVOKED,
                SubscriptionStatus.EXPIRED,
            ):
                user.role = UserRole.USER_FREE
                user.subscription_tier = SubscriptionTier.FREE
                user.cloud_sync_enabled = False
                user.updated_at = now
                quota.cycle_allowance_seconds = FREE_CYCLE_ALLOWANCE_SECONDS
                quota.remaining_seconds = min(quota.remaining_seconds, FREE_CYCLE_ALLOWANCE_SECONDS)
                quota.updated_at = now
            elif notif_type == RTDN_RENEWED and verified.status == SubscriptionStatus.ACTIVE:
                renew_key = f"renew:{purchase_token}:{int(verified.expires_at.timestamp())}"
                if not await self._billing.ledger_exists_by_idempotency_key(renew_key):
                    quota.remaining_seconds = PRO_CYCLE_ALLOWANCE_SECONDS
                    quota.cycle_allowance_seconds = PRO_CYCLE_ALLOWANCE_SECONDS
                    quota.cycle_start_at = now
                    quota.cycle_end_at = verified.expires_at
                    quota.updated_at = now
                    self._quotas.append_ledger(
                        QuotaLedgerEntry(
                            user_id=user.id,
                            delta_seconds=PRO_CYCLE_ALLOWANCE_SECONDS,
                            balance_after_seconds=PRO_CYCLE_ALLOWANCE_SECONDS,
                            reason=QuotaLedgerReason.CYCLE_GRANT,
                            idempotency_key=renew_key,
                            note="Google Play renewal",
                            created_at=now,
                        )
                    )
            elif notif_type == RTDN_IN_GRACE_PERIOD:
                sub.status = SubscriptionStatus.GRACE_PERIOD

    def _decode_pubsub_data(self, raw_b64: str) -> dict[str, object]:
        try:
            decoded = base64.b64decode(raw_b64).decode("utf-8")
            parsed = json.loads(decoded)
            return parsed if isinstance(parsed, dict) else {}
        except Exception:
            return {}
