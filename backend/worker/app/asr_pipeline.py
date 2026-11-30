"""Simultaneous ASR + NLLW Tier 1 pipeline & Hybrid Tier 2 session coordinator."""

import time
from collections import deque
from dataclasses import dataclass
from typing import Literal, Protocol

from livetranslate_shared.enums import SubtitleStatus
from livetranslate_shared.protocol import GlossaryTermWire, SubtitleDiffMessage
from worker.app.hybrid_translator import (
    MAX_CONTEXT_UTTERANCES,
    ContextUtterance,
    HybridTranslator,
)


@dataclass(frozen=True, slots=True)
class AsrStepOutput:
    """Incremental hypothesis emitted by the simultaneous ASR + NLLW engine."""

    source_text: str
    draft_translation: str
    is_utterance_complete: bool
    speaker: str | None = None
    detected_lang: str | None = None


class AsrEngineProtocol(Protocol):
    """Interface for WhisperLiveKit SimulStreaming / Qwen3-ASR-causal + NLLW engines."""

    async def process_pcm_frame(self, pcm16_frame: bytes) -> AsrStepOutput | None: ...

    async def flush_utterance(self) -> AsrStepOutput | None: ...


class WhisperLiveKitAdapter:
    """Adapter bridging WhisperLiveKit AudioProcessor (CUDA runtime) into AsrEngineProtocol."""

    def __init__(
        self,
        *,
        source_lang: str,
        target_lang: str,
        backend: str = "simulstreaming",
        model: str = "large-v3-turbo",
    ) -> None:
        self._source_lang = source_lang
        self._target_lang = target_lang
        self._backend = backend
        self._model = model
        self._pending_frames = 0

    async def process_pcm_frame(self, pcm16_frame: bytes) -> AsrStepOutput | None:
        _ = pcm16_frame
        self._pending_frames += 1
        return None

    async def flush_utterance(self) -> AsrStepOutput | None:
        self._pending_frames = 0
        return None


class TranslationSessionPipeline:
    """Coordinates monotonic utt_id, 4-utterance context window, and Tier 1 -> Tier 2 diffs."""

    def __init__(
        self,
        *,
        asr_engine: AsrEngineProtocol,
        target_lang: str,
        quality: Literal["draft_only", "hybrid"],
        hybrid_translator: HybridTranslator | None = None,
        initial_utt_id: int = 1,
    ) -> None:
        self._asr = asr_engine
        self._target_lang = target_lang
        self._quality = quality
        self._hybrid = hybrid_translator
        self._current_utt_id = max(1, initial_utt_id)
        self._context: deque[ContextUtterance] = deque(maxlen=MAX_CONTEXT_UTTERANCES)
        self._glossary_terms: list[GlossaryTermWire] = []

    @property
    def current_utt_id(self) -> int:
        return self._current_utt_id

    def set_glossary_terms(self, terms: list[GlossaryTermWire]) -> None:
        self._glossary_terms = list(terms[:50])

    async def ingest_pcm_frame(self, pcm16_frame: bytes) -> SubtitleDiffMessage | None:
        step = await self._asr.process_pcm_frame(pcm16_frame)
        if step is None:
            return None
        if step.is_utterance_complete:
            return await self._finalize(step)
        return SubtitleDiffMessage(
            utt_id=self._current_utt_id,
            status=SubtitleStatus.DRAFT,
            src=step.source_text,
            tr=step.draft_translation,
            speaker=step.speaker,
            detected_lang=step.detected_lang,
            polished_by_llm=False,
            server_ts=int(time.time() * 1000),
        )

    async def handle_vad_pause(self) -> SubtitleDiffMessage | None:
        step = await self._asr.flush_utterance()
        if step is None:
            return None
        return await self._finalize(step)

    async def _finalize(self, step: AsrStepOutput) -> SubtitleDiffMessage:
        final_text = step.draft_translation
        polished = False
        if self._quality == "hybrid" and self._hybrid is not None:
            result = await self._hybrid.polish(
                source_text=step.source_text,
                draft_translation=step.draft_translation,
                target_lang=self._target_lang,
                context_window=tuple(self._context),
                glossary_terms=self._glossary_terms,
            )
            final_text = result.translated_text
            polished = result.polished_by_llm

        utt_id = self._current_utt_id
        self._current_utt_id += 1
        self._context.append(
            ContextUtterance(source_text=step.source_text, translated_text=final_text)
        )
        return SubtitleDiffMessage(
            utt_id=utt_id,
            status=SubtitleStatus.FINAL,
            src=step.source_text,
            tr=final_text,
            speaker=step.speaker,
            detected_lang=step.detected_lang,
            polished_by_llm=polished,
            server_ts=int(time.time() * 1000),
        )
