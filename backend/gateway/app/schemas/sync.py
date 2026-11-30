"""Strict Pydantic v2 DTOs for PRO Custom Glossaries & LWW Cloud Sync."""

from datetime import datetime
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field


class StrictSyncModel(BaseModel):
    model_config = ConfigDict(extra="forbid")


class GlossaryTermDto(StrictSyncModel):
    source_term: str = Field(min_length=1, max_length=80)
    target_term: str = Field(min_length=1, max_length=80)


class GlossaryUpsertRequest(StrictSyncModel):
    name: str = Field(min_length=1, max_length=60)
    source_lang: str = Field(min_length=2, max_length=10)
    target_lang: str = Field(min_length=2, max_length=10)
    terms: list[GlossaryTermDto] = Field(default_factory=list, max_length=50)
    updated_at: datetime


class CustomGlossaryDto(StrictSyncModel):
    id: UUID
    name: str = Field(min_length=1, max_length=60)
    source_lang: str = Field(min_length=2, max_length=10)
    target_lang: str = Field(min_length=2, max_length=10)
    terms: list[GlossaryTermDto] = Field(default_factory=list, max_length=50)
    is_deleted: bool = False
    updated_at: datetime


class GlossaryListResponse(StrictSyncModel):
    items: list[CustomGlossaryDto]


class HistoryUtteranceSyncDto(StrictSyncModel):
    id: UUID
    utt_id: int = Field(ge=1)
    source_text: str
    translated_text: str
    speaker: str | None = Field(default=None, max_length=16)
    polished_by_llm: bool = False
    spoken_at: datetime


class HistorySessionSyncDto(StrictSyncModel):
    id: UUID
    title: str = Field(min_length=1, max_length=120)
    source_lang: str = Field(min_length=2, max_length=10)
    target_lang: str = Field(min_length=2, max_length=10)
    utterance_count: int = Field(default=0, ge=0)
    is_deleted: bool = False
    started_at: datetime
    ended_at: datetime | None = None
    updated_at: datetime
    utterances: list[HistoryUtteranceSyncDto] = Field(default_factory=list)


class VocabularyEntrySyncDto(StrictSyncModel):
    id: UUID
    term: str = Field(min_length=1, max_length=120)
    translation: str = Field(min_length=1, max_length=200)
    source_lang: str = Field(min_length=2, max_length=10)
    target_lang: str = Field(min_length=2, max_length=10)
    context_source_sentence: str | None = None
    context_translated_sentence: str | None = None
    is_deleted: bool = False
    created_at: datetime
    updated_at: datetime


class SyncPullRequest(StrictSyncModel):
    since: datetime | None = None
    limit: int = Field(default=100, ge=1, le=200)


class SyncPullResponse(StrictSyncModel):
    server_ts: datetime
    sessions: list[HistorySessionSyncDto]
    vocabulary: list[VocabularyEntrySyncDto]
    glossaries: list[CustomGlossaryDto]
    has_more: bool


class SyncPushRequest(StrictSyncModel):
    sessions: list[HistorySessionSyncDto] = Field(default_factory=list, max_length=50)
    vocabulary: list[VocabularyEntrySyncDto] = Field(default_factory=list, max_length=100)
    glossaries: list[CustomGlossaryDto] = Field(default_factory=list, max_length=20)


class ConflictDto(StrictSyncModel):
    entity_type: Literal["session", "vocabulary", "glossary"]
    entity_id: UUID
    server_updated_at: datetime


class SyncPushResponse(StrictSyncModel):
    server_ts: datetime
    accepted_ids: list[UUID]
    conflicts: list[ConflictDto]
