"""DTO mappers for Cloud Sync entities (Glossaries, History, Vocabulary)."""

from gateway.app.db.models_content import (
    CustomGlossary,
    GlossaryTerm,
    HistorySession,
    HistoryUtterance,
    VocabularyEntry,
)
from gateway.app.schemas.sync import (
    CustomGlossaryDto,
    GlossaryTermDto,
    HistorySessionSyncDto,
    HistoryUtteranceSyncDto,
    VocabularyEntrySyncDto,
)
from gateway.app.services.profile_mapper import ensure_utc


def map_glossary_dto(glossary: CustomGlossary, terms: list[GlossaryTerm]) -> CustomGlossaryDto:
    return CustomGlossaryDto(
        id=glossary.id,
        name=glossary.name,
        source_lang=glossary.source_lang,
        target_lang=glossary.target_lang,
        terms=[
            GlossaryTermDto(source_term=t.source_term, target_term=t.target_term) for t in terms
        ],
        is_deleted=glossary.is_deleted,
        updated_at=ensure_utc(glossary.updated_at),
    )


def map_session_dto(
    session: HistorySession, utterances: list[HistoryUtterance]
) -> HistorySessionSyncDto:
    return HistorySessionSyncDto(
        id=session.id,
        title=session.title,
        source_lang=session.source_lang,
        target_lang=session.target_lang,
        utterance_count=session.utterance_count,
        is_deleted=session.is_deleted,
        started_at=ensure_utc(session.started_at),
        ended_at=ensure_utc(session.ended_at) if session.ended_at else None,
        updated_at=ensure_utc(session.updated_at),
        utterances=[
            HistoryUtteranceSyncDto(
                id=u.id,
                utt_id=u.utt_id,
                source_text=u.source_text,
                translated_text=u.translated_text,
                speaker=u.speaker,
                polished_by_llm=u.polished_by_llm,
                spoken_at=ensure_utc(u.spoken_at),
            )
            for u in utterances
        ],
    )


def map_vocabulary_dto(entry: VocabularyEntry) -> VocabularyEntrySyncDto:
    return VocabularyEntrySyncDto(
        id=entry.id,
        term=entry.term,
        translation=entry.translation,
        source_lang=entry.source_lang,
        target_lang=entry.target_lang,
        context_source_sentence=entry.context_source_sentence,
        context_translated_sentence=entry.context_translated_sentence,
        is_deleted=entry.is_deleted,
        created_at=ensure_utc(entry.created_at),
        updated_at=ensure_utc(entry.updated_at),
    )
