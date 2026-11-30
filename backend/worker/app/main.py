"""WhisperLiveKit GPU Worker FastAPI entrypoint & Redis pool heartbeat."""

import asyncio
import json
from datetime import UTC, datetime

from fastapi import FastAPI, WebSocket
from redis.asyncio import Redis

from worker.app.asr_pipeline import WhisperLiveKitAdapter
from worker.app.config import WorkerSettings, get_worker_settings
from worker.app.hybrid_translator import HybridTranslator
from worker.app.opus_decoder import LibOpusDecoder
from worker.app.ws_handler import (
    AsrFactory,
    DecoderFactory,
    WorkerState,
    handle_worker_websocket,
)


async def publish_worker_heartbeat(redis: Redis, state: WorkerState) -> None:
    """Publish current worker capacity & draining flag to Redis hash workers:pool."""
    payload = {
        "worker_url": state.settings.worker_public_ws_url,
        "active_sessions": state.active_sessions,
        "max_sessions": state.settings.wlk_max_concurrent_sessions,
        "gpu_vram_used_mb": 0,
        "asr_engine": state.settings.wlk_asr_backend,
        "hybrid_llm_available": state.settings.hybrid_llm_enabled,
        "draining": state.draining,
        "last_heartbeat_at": datetime.now(UTC).isoformat(),
    }
    await redis.hset("workers:pool", state.settings.worker_id, json.dumps(payload))


def create_worker_app(
    *,
    settings: WorkerSettings | None = None,
    asr_factory: AsrFactory | None = None,
    decoder_factory: DecoderFactory | None = None,
    hybrid_translator: HybridTranslator | None = None,
) -> FastAPI:
    """Create the standalone/GPU-cluster WhisperLiveKit Worker FastAPI application."""
    cfg = settings or get_worker_settings()
    app = FastAPI(title="LiveTranslate WhisperLiveKit Worker", version="0.1.0")
    state = WorkerState(cfg)
    app.state.worker_state = state

    resolved_asr_factory: AsrFactory = asr_factory or (
        lambda src, tgt: WhisperLiveKitAdapter(
            source_lang=src,
            target_lang=tgt,
            backend=cfg.wlk_asr_backend,
            model=cfg.wlk_whisper_model,
        )
    )
    resolved_decoder_factory: DecoderFactory = decoder_factory or LibOpusDecoder
    resolved_hybrid = hybrid_translator or (
        HybridTranslator(
            base_url=cfg.openai_compat_base_url,
            api_key=cfg.openai_compat_api_key,
            model=cfg.openai_compat_model,
            timeout_ms=cfg.hybrid_llm_timeout_ms,
        )
        if cfg.hybrid_llm_enabled
        else None
    )

    @app.get("/health")
    async def health() -> dict[str, object]:
        return {
            "status": "draining" if state.draining else "ok",
            "mode": cfg.auth_mode,
            "version": "0.1.0",
            "asr_engine": cfg.wlk_asr_backend,
            "hybrid_llm_available": cfg.hybrid_llm_enabled,
            "active_sessions": state.active_sessions,
            "max_sessions": cfg.wlk_max_concurrent_sessions,
        }

    @app.websocket("/v1/stream")
    async def stream_ws(ws: WebSocket) -> None:
        await handle_worker_websocket(
            ws=ws,
            state=state,
            asr_factory=resolved_asr_factory,
            decoder_factory=resolved_decoder_factory,
            hybrid_translator=resolved_hybrid,
        )

    return app


async def heartbeat_loop(redis: Redis, state: WorkerState, interval_seconds: float = 3.0) -> None:
    """Periodic Redis worker pool heartbeat loop."""
    while True:
        await publish_worker_heartbeat(redis, state)
        await asyncio.sleep(interval_seconds)


async def initiate_graceful_drain(
    state: WorkerState, redis: Redis | None = None, *, grace_timeout_seconds: float = 60.0
) -> None:
    """Mark worker draining (DEP-02), publish Redis flag, and wait for active streams."""
    state.draining = True
    if redis is not None:
        await publish_worker_heartbeat(redis, state)
    waited = 0.0
    step = 0.05
    while state.active_sessions > 0 and waited < grace_timeout_seconds:
        await asyncio.sleep(step)
        waited += step
