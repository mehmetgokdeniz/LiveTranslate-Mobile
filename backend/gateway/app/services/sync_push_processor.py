"""Last-Write-Wins (LWW) UTC delta push handlers for Cloud Sync."""

from uuid import UUID

from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.db.models_content import (
    CustomGlossary,
    GlossaryTerm,
    HistorySession,
    HistoryUtterance,
    VocabularyEntry,
)
from gateway.app.repositories.sync_repo import SyncRepository
from gateway.app.schemas.sync import (
    ConflictDto,
    CustomGlossaryDto,
    HistorySessionSyncDto,
    VocabularyEntrySyncDto,
)
from gateway.app.services.profile_mapper import ensure_utc


class SyncPushProcessor:
    """Applies LWW conflict resolution per entity strictly scoped by user_id."""

    def __init__(self, session: AsyncSession, repo: SyncRepository) -> None:
        self._session = session
        self._repo = repo

    async def push_session(
        self,
        user_id: UUID,
        dto: HistorySessionSyncDto,
        accepted: list[UUID],
        conflicts: list[ConflictDto],
    ) -> None:
        existing = await self._repo.get_session_any_owner(dto.id)
        if existing is not None and (
            existing.user_id != user_id
            or ensure_utc(existing.updated_at) > ensure_utc(dto.updated_at)
        ):
            conflicts.append(
                ConflictDto(
                    entity_type="session",
                    entity_id=dto.id,
                    server_updated_at=ensure_utc(existing.updated_at),
                )
            )
            return

        entity = existing or HistorySession(id=dto.id, user_id=user_id)
        entity.title = dto.title
        entity.source_lang = dto.source_lang
        entity.target_lang = dto.target_lang
        entity.utterance_count = dto.utterance_count
        entity.is_deleted = dto.is_deleted
        entity.started_at = ensure_utc(dto.started_at)
        entity.ended_at = ensure_utc(dto.ended_at) if dto.ended_at else None
        entity.updated_at = ensure_utc(dto.updated_at)
        self._session.add(entity)
        await self._session.flush()
        utts = [
            HistoryUtterance(
                id=u.id,
                history_session_id=dto.id,
                utt_id=u.utt_id,
                source_text=u.source_text,
                translated_text=u.translated_text,
                speaker=u.speaker,
                polished_by_llm=u.polished_by_llm,
                spoken_at=ensure_utc(u.spoken_at),
            )
            for u in dto.utterances
        ]
        await self._repo.replace_session_utterances(dto.id, utts)
        accepted.append(dto.id)

    async def push_vocabulary(
        self,
        user_id: UUID,
        dto: VocabularyEntrySyncDto,
        accepted: list[UUID],
        conflicts: list[ConflictDto],
    ) -> None:
        existing = await self._repo.get_vocabulary_any_owner(dto.id)
        if existing is not None and (
            existing.user_id != user_id
            or ensure_utc(existing.updated_at) > ensure_utc(dto.updated_at)
        ):
            conflicts.append(
                ConflictDto(
                    entity_type="vocabulary",
                    entity_id=dto.id,
                    server_updated_at=ensure_utc(existing.updated_at),
                )
            )
            return

        entity = existing or VocabularyEntry(
            id=dto.id, user_id=user_id, created_at=ensure_utc(dto.created_at)
        )
        entity.term = dto.term
        entity.translation = dto.translation
        entity.source_lang = dto.source_lang
        entity.target_lang = dto.target_lang
        entity.context_source_sentence = dto.context_source_sentence
        entity.context_translated_sentence = dto.context_translated_sentence
        entity.is_deleted = dto.is_deleted
        entity.updated_at = ensure_utc(dto.updated_at)
        self._session.add(entity)
        accepted.append(dto.id)

    async def push_glossary(
        self,
        user_id: UUID,
        dto: CustomGlossaryDto,
        accepted: list[UUID],
        conflicts: list[ConflictDto],
    ) -> None:
        existing = await self._repo.get_glossary_any_owner(dto.id)
        if existing is not None and (
            existing.user_id != user_id
            or ensure_utc(existing.updated_at) > ensure_utc(dto.updated_at)
        ):
            conflicts.append(
                ConflictDto(
                    entity_type="glossary",
                    entity_id=dto.id,
                    server_updated_at=ensure_utc(existing.updated_at),
                )
            )
            return

        entity = existing or CustomGlossary(
            id=dto.id, user_id=user_id, created_at=ensure_utc(dto.updated_at)
        )
        entity.name = dto.name
        entity.source_lang = dto.source_lang
        entity.target_lang = dto.target_lang
        entity.is_deleted = dto.is_deleted
        entity.updated_at = ensure_utc(dto.updated_at)
        self._session.add(entity)
        await self._session.flush()
        terms = [
            GlossaryTerm(
                glossary_id=dto.id,
                source_term=t.source_term.strip(),
                target_term=t.target_term.strip(),
                sort_order=idx,
            )
            for idx, t in enumerate(dto.terms)
        ]
        await self._repo.replace_glossary_terms(dto.id, terms)
        accepted.append(dto.id)
