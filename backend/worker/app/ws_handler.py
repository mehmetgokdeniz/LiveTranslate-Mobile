"""WebSocket frame loop for the WhisperLiveKit Worker (keeps main.py <= 200 lines)."""

import hmac
import json
import time
from collections.abc import Callable
from contextlib import suppress
from typing import Literal
from uuid import uuid4

from fastapi import WebSocket, WebSocketDisconnect
from pydantic import ValidationError

from livetranslate_shared.protocol import (
    PingMessage,
    PongMessage,
    SessionConfigMessage,
    SessionReadyMessage,
    VadPauseMessage,
    WsErrorMessage,
)
from worker.app.asr_pipeline import AsrEngineProtocol, TranslationSessionPipeline
from worker.app.config import WorkerSettings
from worker.app.hybrid_translator import HybridTranslator
from worker.app.opus_decoder import (
    GuardedOpusStreamDecoder,
    OpusDecodeError,
    OpusDecoderProtocol,
)

AsrFactory = Callable[[str, str], AsrEngineProtocol]
DecoderFactory = Callable[[], OpusDecoderProtocol]


class WorkerState:
    """Tracks live session counts, cached resumable pipelines, and graceful drain state."""

    def __init__(self, settings: WorkerSettings) -> None:
        self.settings = settings
        self.active_sessions = 0
        self.draining = False
        self.resumable_pipelines: dict[str, tuple[TranslationSessionPipeline, float]] = {}

    def prune_expired_resumes(self) -> None:
        now = time.monotonic()
        expired = [sid for sid, (_, exp) in self.resumable_pipelines.items() if exp <= now]
        for sid in expired:
            del self.resumable_pipelines[sid]


async def handle_worker_websocket(
    *,
    ws: WebSocket,
    state: WorkerState,
    asr_factory: AsrFactory,
    decoder_factory: DecoderFactory,
    hybrid_translator: HybridTranslator | None,
) -> None:
    cfg = state.settings
    if cfg.self_hosted_api_key:
        auth = ws.headers.get("authorization", "")
        token = auth.removeprefix("Bearer ").strip() if auth.startswith("Bearer ") else ""
        if not hmac.compare_digest(token, cfg.self_hosted_api_key):
            await ws.close(code=4001, reason="AUTH_UNAUTHORIZED")
            return

    source_lang = ws.query_params.get("source_lang", "auto")
    target_lang = ws.query_params.get("target_lang", "")
    mode = ws.query_params.get("mode", "")
    codec = ws.query_params.get("codec", "")
    quality_raw = ws.query_params.get("quality", "draft_only")
    resume_id = ws.query_params.get("resume_session_id")

    if (
        not target_lang
        or target_lang == "auto"
        or mode != "diff"
        or codec != "opus"
        or quality_raw not in ("draft_only", "hybrid")
    ):
        await ws.close(code=4000, reason="INVALID_STREAM_PARAMS")
        return

    quality: Literal["draft_only", "hybrid"] = (
        "hybrid" if quality_raw == "hybrid" and cfg.hybrid_llm_enabled else "draft_only"
    )
    if state.draining or state.active_sessions >= cfg.wlk_max_concurrent_sessions:
        await ws.close(code=4503, reason="GPU_CAPACITY_UNAVAILABLE")
        return

    state.prune_expired_resumes()
    resumed = False
    if resume_id:
        cached = state.resumable_pipelines.pop(resume_id, None)
        if cached is None:
            await ws.close(code=4010, reason="RESUME_SESSION_EXPIRED")
            return
        pipeline, _ = cached
        session_id = resume_id
        resumed = True
    else:
        session_id = str(uuid4())
        pipeline = TranslationSessionPipeline(
            asr_engine=asr_factory(source_lang, target_lang),
            target_lang=target_lang,
            quality=quality,
            hybrid_translator=hybrid_translator,
        )

    await ws.accept()
    state.active_sessions += 1
    decoder = GuardedOpusStreamDecoder(decoder_factory())
    try:
        ready = SessionReadyMessage(
            session_id=session_id,
            resume_session_id=session_id,
            effective_quality=quality,
            remaining_seconds=None,
            resumed=resumed,
            server_ts=int(time.time() * 1000),
        )
        await ws.send_json(ready.model_dump(mode="json"))

        while True:
            msg = await ws.receive()
            if msg["type"] == "websocket.disconnect":
                break
            raw_bytes = msg.get("bytes")
            raw_text = msg.get("text")
            if raw_bytes is not None:
                try:
                    pcm = decoder.decode(raw_bytes)
                except OpusDecodeError:
                    if decoder.is_fatal():
                        err = WsErrorMessage(
                            code="AUDIO_FRAME_DECODE_ERROR",
                            message="Audio stream corrupted. Reconnecting...",
                            recoverable=True,
                            server_ts=int(time.time() * 1000),
                        )
                        await ws.send_json(err.model_dump(mode="json"))
                        await ws.close(code=4003, reason="AUDIO_FRAME_DECODE_ERROR")
                        return
                    continue
                diff = await pipeline.ingest_pcm_frame(pcm)
                if diff is not None:
                    await ws.send_json(diff.model_dump(mode="json"))
            elif raw_text is not None:
                await _handle_text_frame(ws, pipeline, raw_text)
    except WebSocketDisconnect:
        pass
    finally:
        state.active_sessions = max(0, state.active_sessions - 1)
        state.resumable_pipelines[session_id] = (pipeline, time.monotonic() + 30.0)


async def _handle_text_frame(
    ws: WebSocket, pipeline: TranslationSessionPipeline, raw_text: str
) -> None:
    try:
        data = json.loads(raw_text)
    except json.JSONDecodeError:
        return
    msg_type = data.get("type") if isinstance(data, dict) else None
    with suppress(ValidationError):
        if msg_type == "session_config":
            cfg_msg = SessionConfigMessage.model_validate(data)
            pipeline.set_glossary_terms(cfg_msg.glossary_terms)
        elif msg_type == "vad_pause":
            VadPauseMessage.model_validate(data)
            diff = await pipeline.handle_vad_pause()
            if diff is not None:
                await ws.send_json(diff.model_dump(mode="json"))
        elif msg_type == "ping":
            ping = PingMessage.model_validate(data)
            pong = PongMessage(client_ts=ping.client_ts, server_ts=int(time.time() * 1000))
            await ws.send_json(pong.model_dump(mode="json"))
