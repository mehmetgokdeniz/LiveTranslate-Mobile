"""Thin FastAPI WebSocket router for /v1/stream (docs/02_TRD Sec. 3.5)."""

from fastapi import APIRouter, WebSocket

from gateway.app.services.stream_coordinator import run_gateway_stream

router = APIRouter(tags=["stream"])


@router.websocket("/v1/stream")
async def stream_endpoint(ws: WebSocket) -> None:
    app_state = ws.app.state
    await run_gateway_stream(
        ws=ws,
        settings=app_state.settings,
        redis=app_state.redis,
        session_factory=app_state.session_factory,
        bridge_factory=app_state.worker_bridge_factory,
    )
