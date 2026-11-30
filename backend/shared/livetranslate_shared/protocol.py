"""Strict Pydantic v2 wire schemas shared by Gateway and GPU Worker (docs/02_TRD Section 3.5)."""

from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from livetranslate_shared.enums import SubtitleStatus

MAX_GLOSSARY_TERMS = 50
MAX_OPUS_FRAME_BYTES = 512


class StrictWireModel(BaseModel):
    """Base model enforcing strict types and forbidding unknown fields at all boundaries."""

    model_config = ConfigDict(extra="forbid", strict=True)


class ErrorDetail(StrictWireModel):
    """Canonical error detail block matching docs/ERROR_CATALOG.md."""

    code: str = Field(min_length=2, max_length=64)
    message: str = Field(min_length=1, max_length=300)
    details: dict[str, str | int | bool | None] | None = None
    request_id: str = Field(min_length=4, max_length=64)


class ErrorEnvelope(StrictWireModel):
    """Standard REST error response envelope."""

    error: ErrorDetail


class GlossaryTermWire(StrictWireModel):
    """Single terminology mapping sent in WebSocket session_config."""

    source_term: str = Field(min_length=1, max_length=80)
    target_term: str = Field(min_length=1, max_length=80)


class SessionReadyMessage(StrictWireModel):
    """Server -> Client handshake acknowledgment."""

    type: Literal["session_ready"] = "session_ready"
    session_id: str = Field(min_length=8, max_length=64)
    resume_session_id: str = Field(min_length=8, max_length=64)
    effective_quality: Literal["draft_only", "hybrid"]
    remaining_seconds: int | None = Field(default=None, ge=0)
    resumed: bool
    server_ts: int = Field(gt=0)


class SessionConfigMessage(StrictWireModel):
    """Client -> Server optional active custom glossary initialization."""

    type: Literal["session_config"] = "session_config"
    glossary_terms: list[GlossaryTermWire] = Field(
        default_factory=list, max_length=MAX_GLOSSARY_TERMS
    )


class VadPauseMessage(StrictWireModel):
    """Client -> Server signal emitted after local VAD 600 ms hang-over silence."""

    type: Literal["vad_pause"] = "vad_pause"
    client_ts: int = Field(gt=0)


class PingMessage(StrictWireModel):
    """Client -> Server application-level latency ping."""

    type: Literal["ping"] = "ping"
    client_ts: int = Field(gt=0)


class PongMessage(StrictWireModel):
    """Server -> Client latency pong response."""

    type: Literal["pong"] = "pong"
    client_ts: int = Field(gt=0)
    server_ts: int = Field(gt=0)


class SubtitleDiffMessage(StrictWireModel):
    """Server -> Client incremental subtitle diff frame (mode=diff)."""

    type: Literal["subtitle_diff"] = "subtitle_diff"
    utt_id: int = Field(ge=1)
    status: SubtitleStatus
    src: str
    tr: str
    speaker: str | None = Field(default=None, max_length=16)
    detected_lang: str | None = Field(default=None, min_length=2, max_length=10)
    polished_by_llm: bool = False
    server_ts: int = Field(gt=0)


class QuotaUpdateMessage(StrictWireModel):
    """Server -> Client periodic Cloud quota telemetry."""

    type: Literal["quota_update"] = "quota_update"
    remaining_seconds: int = Field(ge=0)
    session_debited_seconds: int = Field(ge=0)
    server_ts: int = Field(gt=0)


class WarningMessage(StrictWireModel):
    """Server -> Client non-fatal stream warning (e.g., QUALITY_DOWNGRADED_TO_DRAFT)."""

    type: Literal["warning"] = "warning"
    code: str = Field(min_length=2, max_length=64)
    message: str = Field(min_length=1, max_length=300)


class WsErrorMessage(StrictWireModel):
    """Server -> Client fatal or recoverable WebSocket error frame prior to close."""

    type: Literal["error"] = "error"
    code: str = Field(min_length=2, max_length=64)
    message: str = Field(min_length=1, max_length=300)
    recoverable: bool
    server_ts: int = Field(gt=0)
