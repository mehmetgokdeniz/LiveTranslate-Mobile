"""PRO Custom Glossaries & Last-Write-Wins (LWW) Cloud Sync service."""

from datetime import UTC, datetime
from uuid import UUID

from sqlalchemy.ext.asyncio import AsyncSession

from gateway.app.core.errors import AppDomainError
from gateway.app.db.models_content import CustomGlossary, GlossaryTerm
from gateway.app.repositories.sync_repo import SyncRepository
from gateway.app.repositories.user_repo import UserRepository
from gateway.app.schemas.sync import (
    ConflictDto,
    CustomGlossaryDto,
    GlossaryListResponse,
    GlossaryTermDto,
    GlossaryUpsertRequest,
    SyncPullResponse,
    SyncPushRequest,
    SyncPushResponse,
)
from gateway.app.services.profile_mapper import ensure_utc
from gateway.app.services.sync_mapper import (
    map_glossary_dto,
    map_session_dto,
    map_vocabulary_dto,
)
from gateway.app.services.sync_push_processor import SyncPushProcessor
from livetranslate_shared.enums import SubscriptionTier

MAX_ACTIVE_GLOSSARIES = 20
MAX_TERMS_PER_GLOSSARY = 50


class SyncService:
    """Enforces PRO tier gating, anti-IDOR isolation, glossary caps & UTC LWW sync."""

    def __init__(self, session: AsyncSession) -> None:
        self._session = session
        self._users = UserRepository(session)
        self._repo = SyncRepository(session)
        self._pusher = SyncPushProcessor(session, self._repo)

    async def list_glossaries(
        self, *, user_id: UUID, updated_after: datetime | None
    ) -> GlossaryListResponse:
        await self._require_pro(user_id, require_sync_enabled=False)
        rows = await self._repo.list_glossaries(user_id, updated_after=updated_after)
        terms_map = await self._repo.get_terms_map([g.id for g in rows])
        return GlossaryListResponse(
            items=[map_glossary_dto(g, terms_map.get(g.id, [])) for g in rows]
        )

    async def upsert_glossary(
        self, *, user_id: UUID, glossary_id: UUID, payload: GlossaryUpsertRequest
    ) -> CustomGlossaryDto:
        self._validate_terms(payload.terms)
        async with self._session.begin():
            await self._require_pro(user_id, require_sync_enabled=False)
            existing = await self._repo.get_glossary_any_owner(glossary_id)
            if existing is not None and existing.user_id != user_id:
                raise AppDomainError(
                    "RESOURCE_NOT_FOUND", "The requested item could not be found.", 404
                )
            if (
                existing is None or existing.is_deleted
            ) and await self._repo.count_active_glossaries(user_id) >= MAX_ACTIVE_GLOSSARIES:
                raise AppDomainError(
                    "GLOSSARY_LIMIT_EXCEEDED",
                    "You can save up to 20 custom glossaries with 50 terms each.",
                    400,
                )
            ts = ensure_utc(payload.updated_at)
            entity = existing or CustomGlossary(id=glossary_id, user_id=user_id, created_at=ts)
            entity.name = payload.name.strip()
            entity.source_lang = payload.source_lang.strip()
            entity.target_lang = payload.target_lang.strip()
            entity.is_deleted = False
            entity.updated_at = ts
            self._session.add(entity)
            await self._session.flush()

            term_rows = [
                GlossaryTerm(
                    glossary_id=glossary_id,
                    source_term=t.source_term.strip(),
                    target_term=t.target_term.strip(),
                    sort_order=idx,
                )
                for idx, t in enumerate(payload.terms)
            ]
            await self._repo.replace_glossary_terms(glossary_id, term_rows)
            return map_glossary_dto(entity, term_rows)

    async def delete_glossary(self, *, user_id: UUID, glossary_id: UUID) -> None:
        async with self._session.begin():
            await self._require_pro(user_id, require_sync_enabled=False)
            existing = await self._repo.get_glossary(user_id, glossary_id)
            if existing is None or existing.is_deleted:
                raise AppDomainError(
                    "RESOURCE_NOT_FOUND", "The requested item could not be found.", 404
                )
            existing.is_deleted = True
            existing.updated_at = datetime.now(UTC)

    async def pull_deltas(
        self, *, user_id: UUID, since: datetime | None, limit: int
    ) -> SyncPullResponse:
        await self._require_pro(user_id, require_sync_enabled=True)
        since_utc = ensure_utc(since) if since is not None else None
        sessions = await self._repo.list_sessions_since(user_id, since=since_utc, limit=limit + 1)
        vocab = await self._repo.list_vocabulary_since(user_id, since=since_utc, limit=limit + 1)
        glossaries = await self._repo.list_glossaries(
            user_id, updated_after=since_utc, include_deleted=True, limit=limit + 1
        )
        has_more = len(sessions) > limit or len(vocab) > limit or len(glossaries) > limit
        sessions, vocab, glossaries = sessions[:limit], vocab[:limit], glossaries[:limit]

        utt_map = await self._repo.get_utterances_map([s.id for s in sessions])
        terms_map = await self._repo.get_terms_map([g.id for g in glossaries])
        return SyncPullResponse(
            server_ts=datetime.now(UTC),
            sessions=[map_session_dto(s, utt_map.get(s.id, [])) for s in sessions],
            vocabulary=[map_vocabulary_dto(v) for v in vocab],
            glossaries=[map_glossary_dto(g, terms_map.get(g.id, [])) for g in glossaries],
            has_more=has_more,
        )

    async def push_deltas(self, *, user_id: UUID, payload: SyncPushRequest) -> SyncPushResponse:
        for gloss_dto in payload.glossaries:
            self._validate_terms(gloss_dto.terms)
        accepted: list[UUID] = []
        conflicts: list[ConflictDto] = []
        async with self._session.begin():
            await self._require_pro(user_id, require_sync_enabled=True)
            for sess_dto in payload.sessions:
                await self._pusher.push_session(user_id, sess_dto, accepted, conflicts)
            for vocab_dto in payload.vocabulary:
                await self._pusher.push_vocabulary(user_id, vocab_dto, accepted, conflicts)
            for gloss_dto in payload.glossaries:
                await self._pusher.push_glossary(user_id, gloss_dto, accepted, conflicts)
        return SyncPushResponse(
            server_ts=datetime.now(UTC), accepted_ids=accepted, conflicts=conflicts
        )

    async def _require_pro(self, user_id: UUID, *, require_sync_enabled: bool) -> None:
        user = await self._users.get_by_id(user_id)
        if user is None:
            raise AppDomainError("AUTH_UNAUTHORIZED", "Account not found.", 401)
        if user.subscription_tier != SubscriptionTier.PRO:
            raise AppDomainError(
                "AUTH_FORBIDDEN_TIER", "This feature requires a Pro subscription.", 403
            )
        if require_sync_enabled and not user.cloud_sync_enabled:
            raise AppDomainError("SYNC_DISABLED", "Cloud Sync is turned off in your settings.", 403)

    def _validate_terms(self, terms: list[GlossaryTermDto]) -> None:
        if len(terms) > MAX_TERMS_PER_GLOSSARY:
            raise AppDomainError(
                "GLOSSARY_LIMIT_EXCEEDED",
                "You can save up to 20 custom glossaries with 50 terms each.",
                400,
            )
        seen: set[str] = set()
        for t in terms:
            key = t.source_term.strip().lower()
            if key in seen:
                raise AppDomainError("VALIDATION_ERROR", "Duplicate source terms.", 422)
            seen.add(key)
