"""Development-only database seeder with mandatory production guard (docs/04_DATABASE_SCHEMA)."""

from datetime import UTC, datetime, timedelta
from uuid import uuid4

from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.core.config import GatewaySettings
from gateway.app.core.security import hash_password
from gateway.app.db.models_auth import QuotaLedgerEntry, User, UserQuota
from gateway.app.db.models_content import CustomGlossary, GlossaryTerm
from gateway.app.repositories.user_repo import UserRepository
from livetranslate_shared.enums import QuotaLedgerReason, SubscriptionTier, UserRole
from livetranslate_shared.quota_math import (
    FREE_CYCLE_ALLOWANCE_SECONDS,
    PRO_CYCLE_ALLOWANCE_SECONDS,
)


async def seed_development_data(session: AsyncSession, settings: GatewaySettings) -> int:
    """Seed deterministic dev accounts and sample glossary; strictly forbidden in production."""
    if settings.app_env == "production":
        raise RuntimeError("Destructive seed forbidden in production")

    now = datetime.now(UTC)
    accounts: tuple[tuple[str, str, UserRole, SubscriptionTier, int], ...] = (
        (
            "free@dev.local",
            "Free Dev",
            UserRole.USER_FREE,
            SubscriptionTier.FREE,
            FREE_CYCLE_ALLOWANCE_SECONDS,
        ),
        (
            "pro@dev.local",
            "Pro Dev",
            UserRole.USER_PRO,
            SubscriptionTier.PRO,
            PRO_CYCLE_ALLOWANCE_SECONDS,
        ),
        (
            "admin@dev.local",
            "Admin Ops",
            UserRole.ADMIN,
            SubscriptionTier.PRO,
            PRO_CYCLE_ALLOWANCE_SECONDS,
        ),
    )

    created = 0
    users_repo = UserRepository(session)
    async with session.begin():
        for email, name, role, tier, allowance in accounts:
            if await users_repo.get_by_email_ci(email) is not None:
                continue
            uid = uuid4()
            user = User(
                id=uid,
                email=email,
                password_hash=hash_password("DevPass12345"),
                display_name=name,
                role=role,
                subscription_tier=tier,
                created_at=now,
                updated_at=now,
            )
            session.add(user)
            await session.flush()
            session.add(
                UserQuota(
                    user_id=uid,
                    remaining_seconds=allowance,
                    cycle_allowance_seconds=allowance,
                    cycle_start_at=now,
                    cycle_end_at=now + timedelta(days=30),
                    updated_at=now,
                )
            )
            session.add(
                QuotaLedgerEntry(
                    user_id=uid,
                    delta_seconds=allowance,
                    balance_after_seconds=allowance,
                    reason=QuotaLedgerReason.CYCLE_GRANT,
                    note="Dev seed grant",
                    created_at=now,
                )
            )
            if role == UserRole.USER_PRO:
                glossary_id = uuid4()
                session.add(
                    CustomGlossary(
                        id=glossary_id,
                        user_id=uid,
                        name="Tech & Dev",
                        source_lang="en",
                        target_lang="tr",
                        created_at=now,
                        updated_at=now,
                    )
                )
                session.add(
                    GlossaryTerm(
                        glossary_id=glossary_id,
                        source_term="sharding",
                        target_term="parçalama",
                        sort_order=0,
                    )
                )
            created += 1
    return created
