"""Unit tests for strict Pydantic v2 wire protocol DTOs."""

import pytest
from pydantic import ValidationError

from livetranslate_shared.enums import SubtitleStatus
from livetranslate_shared.protocol import (
    ErrorDetail,
    ErrorEnvelope,
    GlossaryTermWire,
    SessionConfigMessage,
    SessionReadyMessage,
    SubtitleDiffMessage,
    VadPauseMessage,
)


def test_subtitle_diff_draft_and_final_wire_contract() -> None:
    draft = SubtitleDiffMessage(
        utt_id=18,
        status=SubtitleStatus.DRAFT,
        src="If you look closely at the architecture",
        tr="Mimariye yakından bakarsanız",
        speaker="S1",
        detected_lang="en",
        server_ts=1732750106210,
    )
    assert draft.status == SubtitleStatus.DRAFT
    assert draft.polished_by_llm is False

    final = SubtitleDiffMessage(
        utt_id=18,
        status=SubtitleStatus.FINAL,
        src="If you look closely at the architecture, you will notice a bottleneck.",
        tr="Mimariye yakından bakarsanız bir darboğaz fark edeceksiniz.",
        speaker="S1",
        detected_lang="en",
        polished_by_llm=True,
        server_ts=1732750107150,
    )
    assert final.status == SubtitleStatus.FINAL
    assert final.polished_by_llm is True


def test_extra_fields_strictly_forbidden() -> None:
    with pytest.raises(ValidationError):
        VadPauseMessage.model_validate(
            {"type": "vad_pause", "client_ts": 1732750100000, "unexpected": "bad"}
        )


def test_strict_type_rejects_string_for_int_fields() -> None:
    with pytest.raises(ValidationError):
        VadPauseMessage.model_validate({"type": "vad_pause", "client_ts": "1732750100000"})


def test_session_config_enforces_50_term_limit() -> None:
    terms = [GlossaryTermWire(source_term=f"src_{i}", target_term=f"tr_{i}") for i in range(51)]
    with pytest.raises(ValidationError):
        SessionConfigMessage(glossary_terms=terms)


def test_session_ready_allows_null_remaining_seconds_for_self_hosted() -> None:
    ready = SessionReadyMessage(
        session_id="8f2b9d41-6b0e-4d58-9214-4d4a1e8f9a10",
        resume_session_id="8f2b9d41-6b0e-4d58-9214-4d4a1e8f9a10",
        effective_quality="hybrid",
        remaining_seconds=None,
        resumed=False,
        server_ts=1732750100120,
    )
    assert ready.remaining_seconds is None


def test_error_envelope_matches_error_catalog() -> None:
    env = ErrorEnvelope(
        error=ErrorDetail(
            code="QUOTA_EXHAUSTED",
            message="Monthly speech-active quota exhausted.",
            details={"remaining_seconds": 0},
            request_id="req_01JDE4F9A2K3M4N5",
        )
    )
    assert env.error.code == "QUOTA_EXHAUSTED"
