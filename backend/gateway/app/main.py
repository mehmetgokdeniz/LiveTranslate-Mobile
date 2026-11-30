"""LiveTranslate Mobile FastAPI Gateway application factory."""

import hmac
from collections.abc import Awaitable, Callable
from typing import Annotated
from uuid import uuid4

from fastapi import FastAPI, Header, Request, Response
from fastapi.middleware.cors import CORSMiddleware
from redis.asyncio import Redis
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from gateway.app.api.v1.admin import router as admin_router
from gateway.app.api.v1.auth import router as auth_router
from gateway.app.api.v1.billing import router as billing_router
from gateway.app.api.v1.stream import router as stream_router
from gateway.app.api.v1.sync import router as sync_router
from gateway.app.api.v1.users import router as users_router
from gateway.app.core.config import GatewaySettings, get_settings
from gateway.app.core.errors import AppDomainError, register_exception_handlers
from gateway.app.core.metrics import GatewayMetrics
from gateway.app.core.security import (
    GoogleTokenVerifier,
    HttpGoogleTokenVerifier,
    decode_access_token,
)
from gateway.app.db.base import create_db_engine, create_session_factory
from gateway.app.schemas.auth import HealthResponse
from gateway.app.services.google_play_client import (
    GooglePlayVerifier,
    HttpGooglePlayVerifier,
    HttpPubSubOidcVerifier,
    PubSubOidcVerifier,
)
from gateway.app.services.stream_bridge import (
    InProcessWorkerBridgeFactory,
    WorkerBridgeFactoryProtocol,
)
from livetranslate_shared.enums import UserRole
from worker.app.asr_pipeline import WhisperLiveKitAdapter
from worker.app.opus_decoder import LibOpusDecoder

APP_VERSION = "0.1.0"


def _authorize_metrics(authorization: str | None, settings: GatewaySettings) -> None:
    if not authorization or not authorization.startswith("Bearer "):
        raise AppDomainError("AUTH_UNAUTHORIZED", "Metrics require authentication.", 401)
    token = authorization.removeprefix("Bearer ").strip()
    if settings.metrics_scrape_token and hmac.compare_digest(token, settings.metrics_scrape_token):
        return
    claims = decode_access_token(token, settings)
    if claims.role != UserRole.ADMIN:
        raise AppDomainError(
            "AUTH_FORBIDDEN_ROLE", "You do not have permission to perform this action.", 403
        )


def create_app(
    *,
    settings: GatewaySettings | None = None,
    session_factory: async_sessionmaker[AsyncSession] | None = None,
    redis_client: Redis | None = None,
    google_verifier: GoogleTokenVerifier | None = None,
    worker_bridge_factory: WorkerBridgeFactoryProtocol | None = None,
    play_verifier: GooglePlayVerifier | None = None,
    pubsub_verifier: PubSubOidcVerifier | None = None,
) -> FastAPI:
    """Create and wire the FastAPI Gateway with strict error envelopes and DI state."""
    resolved_settings = settings or get_settings()
    app = FastAPI(title="LiveTranslate Mobile Gateway", version=APP_VERSION)

    app.state.settings = resolved_settings
    if session_factory is None:
        engine = create_db_engine(resolved_settings.database_url)
        app.state.engine = engine
        app.state.session_factory = create_session_factory(engine)
    else:
        app.state.session_factory = session_factory

    app.state.redis = redis_client or Redis.from_url(resolved_settings.redis_url)
    app.state.google_verifier = google_verifier or HttpGoogleTokenVerifier(
        expected_client_id=resolved_settings.google_oauth_client_id
    )
    app.state.play_verifier = play_verifier or HttpGooglePlayVerifier(
        service_account_json=resolved_settings.google_play_service_account_json
    )
    app.state.pubsub_verifier = pubsub_verifier or HttpPubSubOidcVerifier()
    app.state.metrics = GatewayMetrics()
    app.state.worker_bridge_factory = worker_bridge_factory or InProcessWorkerBridgeFactory(
        asr_factory=lambda src, tgt: WhisperLiveKitAdapter(
            source_lang=src, target_lang=tgt, backend=resolved_settings.wlk_asr_backend
        ),
        decoder_factory=LibOpusDecoder,
    )

    app.add_middleware(
        CORSMiddleware,
        allow_origins=resolved_settings.cors_origin_list,
        allow_credentials=True,
        allow_methods=["GET", "POST", "PUT", "PATCH", "DELETE"],
        allow_headers=["Authorization", "Content-Type"],
    )

    @app.middleware("http")
    async def attach_security_headers(
        request: Request,
        call_next: Callable[[Request], Awaitable[Response]],
    ) -> Response:
        req_id = f"req_{uuid4().hex[:16]}"
        request.state.request_id = req_id
        response = await call_next(request)
        response.headers["X-Request-ID"] = req_id
        response.headers["X-Content-Type-Options"] = "nosniff"
        response.headers["X-Frame-Options"] = "DENY"
        response.headers["Referrer-Policy"] = "no-referrer"
        response.headers["Permissions-Policy"] = "camera=(), microphone=(), geolocation=()"
        if request.url.path.startswith("/api/v1/"):
            response.headers["Cache-Control"] = "no-store"
        if resolved_settings.app_env == "production":
            response.headers["Strict-Transport-Security"] = "max-age=31536000; includeSubDomains"
        return response

    register_exception_handlers(app)

    @app.get("/health", response_model=HealthResponse, tags=["health"])
    async def health() -> HealthResponse:
        return HealthResponse(
            status="ok",
            mode=resolved_settings.auth_mode,
            version=APP_VERSION,
            asr_engine=resolved_settings.wlk_asr_backend,
            hybrid_llm_available=resolved_settings.hybrid_llm_enabled,
        )

    @app.get("/metrics", tags=["health"])
    async def metrics(authorization: Annotated[str | None, Header()] = None) -> Response:
        _authorize_metrics(authorization, resolved_settings)
        metrics_obj: GatewayMetrics = app.state.metrics
        return Response(content=metrics_obj.render_prometheus(), media_type="text/plain")

    app.include_router(auth_router)
    app.include_router(users_router)
    app.include_router(admin_router)
    app.include_router(stream_router)
    app.include_router(billing_router)
    app.include_router(sync_router)
    return app
