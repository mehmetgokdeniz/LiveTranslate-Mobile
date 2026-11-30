"""ORM model registry imported by Alembic and runtime services."""

from gateway.app.db.base import Base
from gateway.app.db.models_auth import (
    QuotaLedgerEntry,
    RefreshToken,
    Subscription,
    TranslationSession,
    User,
    UserQuota,
)
from gateway.app.db.models_content import (
    CustomGlossary,
    GlossaryTerm,
    HistorySession,
    HistoryUtterance,
    VocabularyEntry,
)

__all__ = [
    "Base",
    "CustomGlossary",
    "GlossaryTerm",
    "HistorySession",
    "HistoryUtterance",
    "QuotaLedgerEntry",
    "RefreshToken",
    "Subscription",
    "TranslationSession",
    "User",
    "UserQuota",
    "VocabularyEntry",
]
