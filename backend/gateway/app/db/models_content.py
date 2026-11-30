"""Cloud Sync ORM models: Custom Glossaries, History & Vocabulary (docs/04_DATABASE_SCHEMA)."""

from datetime import UTC, datetime
from uuid import UUID, uuid4

from sqlalchemy import (
    Boolean,
    CheckConstraint,
    DateTime,
    ForeignKey,
    Index,
    Integer,
    String,
    Text,
    UniqueConstraint,
    Uuid,
)
from sqlalchemy.orm import Mapped, mapped_column

from gateway.app.db.base import Base


def _utc_now() -> datetime:
    return datetime.now(UTC)


class CustomGlossary(Base):
    __tablename__ = "custom_glossaries"
    __table_args__ = (Index("ix_custom_glossaries_user_updated", "user_id", "updated_at"),)

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True)
    user_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    name: Mapped[str] = mapped_column(String(60), nullable=False)
    source_lang: Mapped[str] = mapped_column(String(10), nullable=False)
    target_lang: Mapped[str] = mapped_column(String(10), nullable=False)
    is_deleted: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now, onupdate=_utc_now
    )


class GlossaryTerm(Base):
    __tablename__ = "glossary_terms"
    __table_args__ = (
        UniqueConstraint("glossary_id", "source_term", name="uq_glossary_source_term"),
    )

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True, default=uuid4)
    glossary_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("custom_glossaries.id", ondelete="CASCADE"), nullable=False
    )
    source_term: Mapped[str] = mapped_column(String(80), nullable=False)
    target_term: Mapped[str] = mapped_column(String(80), nullable=False)
    sort_order: Mapped[int] = mapped_column(Integer, nullable=False, default=0)


class HistorySession(Base):
    __tablename__ = "history_sessions"
    __table_args__ = (
        CheckConstraint("utterance_count >= 0", name="chk_history_utterance_count_nonneg"),
        Index("ix_history_sessions_user_updated", "user_id", "updated_at"),
    )

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True)
    user_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    title: Mapped[str] = mapped_column(String(120), nullable=False)
    source_lang: Mapped[str] = mapped_column(String(10), nullable=False)
    target_lang: Mapped[str] = mapped_column(String(10), nullable=False)
    utterance_count: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    is_deleted: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    started_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    ended_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now, onupdate=_utc_now
    )


class HistoryUtterance(Base):
    __tablename__ = "history_utterances"
    __table_args__ = (
        CheckConstraint("utt_id > 0", name="chk_history_utt_id_pos"),
        UniqueConstraint("history_session_id", "utt_id", name="uq_history_session_utt"),
    )

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True)
    history_session_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("history_sessions.id", ondelete="CASCADE"), nullable=False
    )
    utt_id: Mapped[int] = mapped_column(Integer, nullable=False)
    source_text: Mapped[str] = mapped_column(Text, nullable=False)
    translated_text: Mapped[str] = mapped_column(Text, nullable=False)
    speaker: Mapped[str | None] = mapped_column(String(16), nullable=True)
    polished_by_llm: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    spoken_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)


class VocabularyEntry(Base):
    __tablename__ = "vocabulary_entries"
    __table_args__ = (Index("ix_vocabulary_user_updated", "user_id", "updated_at"),)

    id: Mapped[UUID] = mapped_column(Uuid, primary_key=True)
    user_id: Mapped[UUID] = mapped_column(
        Uuid, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    term: Mapped[str] = mapped_column(String(120), nullable=False)
    translation: Mapped[str] = mapped_column(String(200), nullable=False)
    source_lang: Mapped[str] = mapped_column(String(10), nullable=False)
    target_lang: Mapped[str] = mapped_column(String(10), nullable=False)
    context_source_sentence: Mapped[str | None] = mapped_column(Text, nullable=True)
    context_translated_sentence: Mapped[str | None] = mapped_column(Text, nullable=True)
    is_deleted: Mapped[bool] = mapped_column(Boolean, nullable=False, default=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, default=_utc_now, onupdate=_utc_now
    )
