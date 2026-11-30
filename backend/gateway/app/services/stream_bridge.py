"""Worker bridge abstraction connecting Gateway /v1/stream to GPU Worker pipelines."""

import json
import time
from contextlib import suppress
from typing import Literal, Protocol

from fastapi import WebSocket
from pydantic import ValidationError

from livetranslate_shared.protocol import (
    PingMessage,
    PongMessage,
    SessionConfigMessage,
    SubtitleDiffMessage,
    VadPauseMessage,
)
from worker.app.asr_pipeline import AsrEngineProtocol, TranslationSessionPipeline
from worker.app.hybrid_translator import HybridTranslator
from worker.app.opus_decoder import (
    GuardedOpusStreamDecoder,
    OpusDecoderProtocol,
)


class WorkerSessionProtocol(Protocol):
    """Active worker stream session bridged by the Gateway."""

    @property
    def current_utt_id(self) -> int: ...

    async def send_session_config(self, config: SessionConfigMessage) -> None: ...

    async def process_opus_frame(self, raw_opus: bytes) -> SubtitleDiffMessage | None: ...

    async def send_vad_pause(self) -> SubtitleDiffMessage | None: ...

    async def close(self) -> None: ...


class WorkerBridgeFactoryProtocol(Protocol):
    """Factory that opens (or reattaches) a worker session for a Gateway WebSocket."""

    async def open_session(
        self,
        *,
        worker_url: str,
        session_id: str,
        source_lang: str,
        target_lang: str,
        quality: Literal["draft_only", "hybrid"],
        initial_utt_id: int,
    ) -> WorkerSessionProtocol: ...


class InProcessWorkerSession:
    """Runs Worker OpusDecoder + TranslationSessionPipeline in-process (tests/self-host)."""

    def __init__(
        self,
        *,
        pipeline: TranslationSessionPipeline,
        decoder: GuardedOpusStreamDecoder,
    ) -> None:
        self._pipeline = pipeline
        self._decoder = decoder

    @property
    def current_utt_id(self) -> int:
        return self._pipeline.current_utt_id

    @property
    def is_decode_fatal(self) -> bool:
        return self._decoder.is_fatal()

    async def send_session_config(self, config: SessionConfigMessage) -> None:
        self._pipeline.set_glossary_terms(config.glossary_terms)

    async def process_opus_frame(self, raw_opus: bytes) -> SubtitleDiffMessage | None:
        pcm = self._decoder.decode(raw_opus)
        return await self._pipeline.ingest_pcm_frame(pcm)

    async def send_vad_pause(self) -> SubtitleDiffMessage | None:
        return await self._pipeline.handle_vad_pause()

    async def close(self) -> None:
        return None


class InProcessWorkerBridgeFactory:
    """Bridge factory creating deterministic in-process Worker sessions preserving resume state."""

    def __init__(
        self,
        *,
        asr_factory: object,
        decoder_factory: object,
        hybrid_translator: HybridTranslator | None = None,
    ) -> None:
        self._asr_factory = asr_factory
        self._decoder_factory = decoder_factory
        self._hybrid = hybrid_translator

    async def open_session(
        self,
        *,
        worker_url: str,
        session_id: str,
        source_lang: str,
        target_lang: str,
        quality: Literal["draft_only", "hybrid"],
        initial_utt_id: int,
    ) -> WorkerSessionProtocol:
        _ = (worker_url, session_id)
        if not callable(self._asr_factory) or not callable(self._decoder_factory):
            raise RuntimeError("Invalid worker factories configured")
        asr: AsrEngineProtocol = self._asr_factory(source_lang, target_lang)
        decoder_impl: OpusDecoderProtocol = self._decoder_factory()
        pipeline = TranslationSessionPipeline(
            asr_engine=asr,
            target_lang=target_lang,
            quality=quality,
            hybrid_translator=self._hybrid,
            initial_utt_id=initial_utt_id,
        )
        return InProcessWorkerSession(
            pipeline=pipeline, decoder=GuardedOpusStreamDecoder(decoder_impl)
        )


async def handle_client_text_frame(
    ws: WebSocket, worker_session: WorkerSessionProtocol, raw_text: str
) -> None:
    """Validate and dispatch JSON control frames (session_config, vad_pause, ping)."""
    try:
        data = json.loads(raw_text)
    except json.JSONDecodeError:
        return
    msg_type = data.get("type") if isinstance(data, dict) else None
    with suppress(ValidationError):
        if msg_type == "session_config":
            await worker_session.send_session_config(SessionConfigMessage.model_validate(data))
        elif msg_type == "vad_pause":
            VadPauseMessage.model_validate(data)
            diff = await worker_session.send_vad_pause()
            if diff is not None:
                await ws.send_json(diff.model_dump(mode="json"))
        elif msg_type == "ping":
            ping = PingMessage.model_validate(data)
            pong = PongMessage(client_ts=ping.client_ts, server_ts=int(time.time() * 1000))
            await ws.send_json(pong.model_dump(mode="json"))
