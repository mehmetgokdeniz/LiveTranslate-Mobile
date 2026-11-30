"""Real-time WebSocket stream coordinator: worker routing, quota checkpoints & diff relay."""

import time
from uuid import uuid4

import anyio
from fastapi import WebSocket, WebSocketDisconnect
from redis.asyncio import Redis
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from gateway.app.core.config import GatewaySettings
from gateway.app.services.quota_service import QuotaService
from gateway.app.services.stream_auth import StreamAdmissionError, admit_stream
from gateway.app.services.stream_bridge import (
    WorkerBridgeFactoryProtocol,
    handle_client_text_frame,
)
from gateway.app.services.worker_router import WorkerRouter, WorkerRouterError
from livetranslate_shared.protocol import (
    QuotaUpdateMessage,
    SessionReadyMessage,
    WarningMessage,
    WsErrorMessage,
)
from livetranslate_shared.quota_math import (
    FRAMES_PER_SECOND,
    MID_SESSION_FLUSH_FRAME_THRESHOLD,
    compute_final_flush_debit,
    compute_mid_session_debit,
)
from worker.app.opus_decoder import MAX_CONSECUTIVE_DECODE_ERRORS, OpusDecodeError


async def _send_ws_error_and_close(
    ws: WebSocket, *, ws_code: int, code: str, message: str, recoverable: bool
) -> None:
    err = WsErrorMessage(
        code=code, message=message, recoverable=recoverable, server_ts=int(time.time() * 1000)
    )
    await ws.send_json(err.model_dump(mode="json"))
    await ws.close(code=ws_code, reason=code)


async def run_gateway_stream(
    *,
    ws: WebSocket,
    settings: GatewaySettings,
    redis: Redis,
    session_factory: async_sessionmaker[AsyncSession],
    bridge_factory: WorkerBridgeFactoryProtocol,
) -> None:
    try:
        admitted = await admit_stream(ws=ws, settings=settings, session_factory=session_factory)
    except StreamAdmissionError as exc:
        await ws.close(code=exc.ws_code, reason=exc.reason)
        return

    principal = admitted.principal
    remaining_seconds = admitted.remaining_seconds
    router = WorkerRouter(redis)
    session_id = admitted.params.resume_session_id or str(uuid4())
    resumed, initial_utt_id = False, 1
    worker_id, worker_url = "self-hosted-local", "inprocess://worker"

    try:
        if principal is not None:
            if admitted.params.resume_session_id is not None:
                rec = await router.claim_resume_record(
                    resume_session_id=admitted.params.resume_session_id,
                    authenticated_user_id=principal.user_id,
                )
                worker_id, worker_url, initial_utt_id, resumed = (
                    rec.worker_id,
                    rec.worker_url,
                    rec.last_utt_id,
                    True,
                )
            else:
                selected = await router.select_least_loaded_worker()
                worker_id, worker_url = selected.worker_id, selected.worker_url
            await router.acquire_session_slot(
                user_id=principal.user_id, session_id=session_id, tier=principal.tier
            )
    except WorkerRouterError as exc:
        await ws.close(code=exc.ws_code, reason=exc.code)
        return

    worker_session = await bridge_factory.open_session(
        worker_url=worker_url,
        session_id=session_id,
        source_lang=admitted.params.source_lang,
        target_lang=admitted.params.target_lang,
        quality=admitted.effective_quality,
        initial_utt_id=initial_utt_id,
    )
    await ws.accept()
    if principal is not None:
        await router.save_resume_record(
            resume_session_id=session_id,
            user_id=principal.user_id,
            worker_id=worker_id,
            worker_url=worker_url,
            last_utt_id=worker_session.current_utt_id,
            ttl_seconds=3600,
        )
    unbilled_frames, total_debited, consecutive_errs = 0, 0, 0
    try:
        ready = SessionReadyMessage(
            session_id=session_id,
            resume_session_id=session_id,
            effective_quality=admitted.effective_quality,
            remaining_seconds=remaining_seconds,
            resumed=resumed,
            server_ts=int(time.time() * 1000),
        )
        await ws.send_json(ready.model_dump(mode="json"))
        if admitted.downgraded_to_draft:
            warn = WarningMessage(
                code="QUALITY_DOWNGRADED_TO_DRAFT",
                message="Hybrid LLM polish requires Pro tier; streaming in Draft-Only NLLW mode.",
            )
            await ws.send_json(warn.model_dump(mode="json"))

        while True:
            msg = await ws.receive()
            if msg["type"] == "websocket.disconnect":
                break
            raw_bytes, raw_text = msg.get("bytes"), msg.get("text")
            if raw_bytes is not None:
                try:
                    diff = await worker_session.process_opus_frame(raw_bytes)
                    consecutive_errs = 0
                except OpusDecodeError:
                    consecutive_errs += 1
                    if consecutive_errs >= MAX_CONSECUTIVE_DECODE_ERRORS:
                        await _send_ws_error_and_close(
                            ws,
                            ws_code=4003,
                            code="AUDIO_FRAME_DECODE_ERROR",
                            message="Audio stream corrupted. Reconnecting...",
                            recoverable=True,
                        )
                        return
                    continue
                if diff is not None:
                    await ws.send_json(diff.model_dump(mode="json"))
                if principal is not None and remaining_seconds is not None:
                    unbilled_frames += 1
                    threshold = min(
                        MID_SESSION_FLUSH_FRAME_THRESHOLD,
                        max(FRAMES_PER_SECOND, remaining_seconds * FRAMES_PER_SECOND),
                    )
                    if unbilled_frames >= threshold:
                        mid = compute_mid_session_debit(unbilled_frames)
                        unbilled_frames = mid.remainder_frames
                        async with session_factory() as db:
                            debited, remaining_seconds = await QuotaService(
                                db
                            ).debit_session_seconds(
                                user_id=principal.user_id, requested_seconds=mid.debited_seconds
                            )
                        total_debited += debited
                        await ws.send_json(
                            QuotaUpdateMessage(
                                remaining_seconds=remaining_seconds,
                                session_debited_seconds=total_debited,
                                server_ts=int(time.time() * 1000),
                            ).model_dump(mode="json")
                        )
                        if remaining_seconds == 0:
                            await _send_ws_error_and_close(
                                ws,
                                ws_code=4002,
                                code="QUOTA_EXHAUSTED",
                                message="Monthly speech-active quota exhausted.",
                                recoverable=False,
                            )
                            return
            elif raw_text is not None:
                await handle_client_text_frame(ws, worker_session, raw_text)
    except WebSocketDisconnect:
        pass
    finally:
        with anyio.CancelScope(shield=True):
            if principal is not None:
                final_sec = compute_final_flush_debit(unbilled_frames)
                if final_sec > 0:
                    async with session_factory() as db:
                        await QuotaService(db).debit_session_seconds(
                            user_id=principal.user_id, requested_seconds=final_sec
                        )
                await router.save_resume_record(
                    resume_session_id=session_id,
                    user_id=principal.user_id,
                    worker_id=worker_id,
                    worker_url=worker_url,
                    last_utt_id=worker_session.current_utt_id,
                )
                await router.release_session_slot(user_id=principal.user_id, session_id=session_id)
            await worker_session.close()
