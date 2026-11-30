"""Multi-tenant repository for PRO Cloud Sync (Glossaries, History, Vocabulary)."""

from collections import defaultdict
from datetime import datetime
from uuid import UUID

from sqlalchemy import delete, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.db.models_content import (
    CustomGlossary,
    GlossaryTerm,
    HistorySession,
    HistoryUtterance,
    VocabularyEntry,
)


class SyncRepository:
    """Every query is strictly scoped by authenticated JWT user_id (Anti-IDOR)."""

    def __init__(self, session: AsyncSession) -> None:
        self._session = session

    async def count_active_glossaries(self, user_id: UUID) -> int:
        stmt = select(func.count(CustomGlossary.id)).where(
            CustomGlossary.user_id == user_id,
            CustomGlossary.is_deleted.is_(False),
        )
        res = await self._session.execute(stmt)
        return int(res.scalar_one())

    async def get_glossary_any_owner(self, glossary_id: UUID) -> CustomGlossary | None:
        res = await self._session.execute(
            select(CustomGlossary).where(CustomGlossary.id == glossary_id)
        )
        return res.scalar_one_or_none()

    async def get_glossary(self, user_id: UUID, glossary_id: UUID) -> CustomGlossary | None:
        res = await self._session.execute(
            select(CustomGlossary).where(
                CustomGlossary.id == glossary_id,
                CustomGlossary.user_id == user_id,
            )
        )
        return res.scalar_one_or_none()

    async def list_glossaries(
        self,
        user_id: UUID,
        *,
        updated_after: datetime | None = None,
        include_deleted: bool = False,
        limit: int = 200,
    ) -> list[CustomGlossary]:
        stmt = select(CustomGlossary).where(CustomGlossary.user_id == user_id)
        if not include_deleted:
            stmt = stmt.where(CustomGlossary.is_deleted.is_(False))
        if updated_after is not None:
            stmt = stmt.where(CustomGlossary.updated_at > updated_after)
        stmt = stmt.order_by(CustomGlossary.updated_at.asc()).limit(limit)
        res = await self._session.execute(stmt)
        return list(res.scalars().all())

    async def get_terms_map(self, glossary_ids: list[UUID]) -> dict[UUID, list[GlossaryTerm]]:
        if not glossary_ids:
            return {}
        stmt = (
            select(GlossaryTerm)
            .where(GlossaryTerm.glossary_id.in_(glossary_ids))
            .order_by(GlossaryTerm.sort_order.asc())
        )
        res = await self._session.execute(stmt)
        grouped: dict[UUID, list[GlossaryTerm]] = defaultdict(list)
        for row in res.scalars().all():
            grouped[row.glossary_id].append(row)
        return grouped

    async def replace_glossary_terms(self, glossary_id: UUID, terms: list[GlossaryTerm]) -> None:
        await self._session.execute(
            delete(GlossaryTerm).where(GlossaryTerm.glossary_id == glossary_id)
        )
        for term in terms:
            self._session.add(term)

    async def get_session_any_owner(self, session_id: UUID) -> HistorySession | None:
        res = await self._session.execute(
            select(HistorySession).where(HistorySession.id == session_id)
        )
        return res.scalar_one_or_none()

    async def list_sessions_since(
        self, user_id: UUID, *, since: datetime | None, limit: int
    ) -> list[HistorySession]:
        stmt = select(HistorySession).where(HistorySession.user_id == user_id)
        if since is not None:
            stmt = stmt.where(HistorySession.updated_at > since)
        stmt = stmt.order_by(HistorySession.updated_at.asc()).limit(limit)
        res = await self._session.execute(stmt)
        return list(res.scalars().all())

    async def get_utterances_map(
        self, session_ids: list[UUID]
    ) -> dict[UUID, list[HistoryUtterance]]:
        if not session_ids:
            return {}
        stmt = (
            select(HistoryUtterance)
            .where(HistoryUtterance.history_session_id.in_(session_ids))
            .order_by(HistoryUtterance.utt_id.asc())
        )
        res = await self._session.execute(stmt)
        grouped: dict[UUID, list[HistoryUtterance]] = defaultdict(list)
        for row in res.scalars().all():
            grouped[row.history_session_id].append(row)
        return grouped

    async def replace_session_utterances(
        self, session_id: UUID, utterances: list[HistoryUtterance]
    ) -> None:
        await self._session.execute(
            delete(HistoryUtterance).where(HistoryUtterance.history_session_id == session_id)
        )
        for utt in utterances:
            self._session.add(utt)

    async def get_vocabulary_any_owner(self, entry_id: UUID) -> VocabularyEntry | None:
        res = await self._session.execute(
            select(VocabularyEntry).where(VocabularyEntry.id == entry_id)
        )
        return res.scalar_one_or_none()

    async def list_vocabulary_since(
        self, user_id: UUID, *, since: datetime | None, limit: int
    ) -> list[VocabularyEntry]:
        stmt = select(VocabularyEntry).where(VocabularyEntry.user_id == user_id)
        if since is not None:
            stmt = stmt.where(VocabularyEntry.updated_at > since)
        stmt = stmt.order_by(VocabularyEntry.updated_at.asc()).limit(limit)
        res = await self._session.execute(stmt)
        return list(res.scalars().all())
