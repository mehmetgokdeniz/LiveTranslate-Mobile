"""Production hardening, security controls & latency smoke tests (PROD_CONFIG.md)."""

import time

import pytest
from fakeredis.aioredis import FakeRedis
from fastapi.testclient import TestClient
from pydantic import ValidationError
from sqlalchemy.ext.asyncio import AsyncSession, create_async_engine

from gateway.app.core.config import GatewaySettings
from gateway.app.core.logging_utils import redact_sensitive_mapping
from gateway.app.main import create_app
from gateway.app.scripts.seed import seed_development_data
from worker.app.asr_pipeline import AsrStepOutput
from worker.app.config import WorkerSettings
from worker.app.main import create_worker_app, initiate_graceful_drain
from worker.app.opus_decoder import PCM16_FRAME_BYTES
from worker.app.ws_handler import WorkerState


class _FastStubDecoder:
    def decode_frame(self, opus_packet: bytes) -> bytes:
        _ = opus_packet
        return b"\x01\x00" * (PCM16_FRAME_BYTES // 2)


class _FastStubAsr:
    async def process_pcm_frame(self, pcm16_frame: bytes) -> AsrStepOutput | None:
        _ = pcm16_frame
        return AsrStepOutput(
            source_text="Hello world",
            draft_translation="Merhaba dunya",
            is_utterance_complete=False,
            speaker="S1",
            detected_lang="en",
        )

    async def flush_utterance(self) -> AsrStepOutput | None:
        return None


def test_sec01_production_fail_fast_rejects_weak_secrets_and_wildcard_cors() -> None:
    with pytest.raises(ValidationError, match="JWT_SECRET_KEY"):
        GatewaySettings(
            app_env="production",
            auth_mode="cloud",
            jwt_secret_key="dev-only-short-key-000000000000000000000000000",
            google_oauth_client_id="client.apps.googleusercontent.com",
            google_pubsub_audience="https://api.livetranslate.app/api/v1/billing/google/rtdn",
            cors_allowed_origins="https://livetranslate.app",
        )

    with pytest.raises(ValidationError, match="Wildcard CORS"):
        GatewaySettings(
            app_env="production",
            auth_mode="cloud",
            jwt_secret_key="a" * 64,
            google_oauth_client_id="client.apps.googleusercontent.com",
            google_pubsub_audience="https://api.livetranslate.app/api/v1/billing/google/rtdn",
            cors_allowed_origins="*",
        )

    with pytest.raises(ValidationError, match="GOOGLE_PUBSUB_AUDIENCE"):
        GatewaySettings(
            app_env="production",
            auth_mode="cloud",
            jwt_secret_key="a" * 64,
            google_oauth_client_id="client.apps.googleusercontent.com",
            google_pubsub_audience="",
            cors_allowed_origins="https://livetranslate.app",
        )


def test_sec02_log_scrubber_strips_tokens_passwords_and_audio() -> None:
    raw: dict[str, object] = {
        "request_id": "req_123",
        "Authorization": "Bearer secret-jwt",
        "password": "MyPassword123",
        "nested": {
            "refresh_token": "tok_abc",
            "purchase_token": "play_xyz",
            "pcm": b"\x00\x01",
            "safe": "ok",
        },
    }
    cleaned = redact_sensitive_mapping(raw)
    assert cleaned["request_id"] == "req_123"
    assert cleaned["Authorization"] == "[REDACTED]"
    assert cleaned["password"] == "[REDACTED]"
    nested = cleaned["nested"]
    assert isinstance(nested, dict)
    assert nested["refresh_token"] == "[REDACTED]"
    assert nested["purchase_token"] == "[REDACTED]"
    assert nested["pcm"] == "[REDACTED]"
    assert nested["safe"] == "ok"


async def test_db02_seed_script_refuses_production_environment() -> None:
    prod_settings = GatewaySettings(
        app_env="production",
        auth_mode="cloud",
        jwt_secret_key="b" * 64,
        google_oauth_client_id="client.apps.googleusercontent.com",
        google_pubsub_audience="https://api.livetranslate.app/api/v1/billing/google/rtdn",
        cors_allowed_origins="https://livetranslate.app",
    )
    engine = create_async_engine("sqlite+aiosqlite:///:memory:")
    try:
        async with AsyncSession(engine) as session:
            with pytest.raises(RuntimeError, match="Destructive seed forbidden in production"):
                await seed_development_data(session, prod_settings)
    finally:
        await engine.dispose()


async def test_dep02_worker_graceful_drain_and_ops04_metrics() -> None:
    redis = FakeRedis(decode_responses=False)
    try:
        worker_app = create_worker_app(settings=WorkerSettings(auth_mode="self_hosted"))
        state: WorkerState = worker_app.state.worker_state
        await initiate_graceful_drain(state, redis, grace_timeout_seconds=0.1)
        assert state.draining is True
        client = TestClient(worker_app)
        assert client.get("/health").json()["status"] == "draining"

        gw_app = create_app(
            settings=GatewaySettings(
                auth_mode="self_hosted",
                metrics_scrape_token="test-metrics-secret-token",
            ),
            redis_client=redis,
        )
        gw_client = TestClient(gw_app)
        assert gw_client.get("/metrics").status_code == 401
        metrics_resp = gw_client.get(
            "/metrics", headers={"Authorization": "Bearer test-metrics-secret-token"}
        )
        assert metrics_resp.status_code == 200
        assert "ws_active_sessions" in metrics_resp.text
        assert "first_word_latency_ms" in metrics_resp.text
        assert "llm_fallback_total" in metrics_resp.text
    finally:
        await redis.aclose()


def test_prf04_worker_first_word_draft_latency_under_700ms_budget() -> None:
    worker_app = create_worker_app(
        settings=WorkerSettings(auth_mode="self_hosted", hybrid_llm_enabled=False),
        asr_factory=lambda _src, _tgt: _FastStubAsr(),
        decoder_factory=_FastStubDecoder,
    )
    client = TestClient(worker_app)
    url = "/v1/stream?source_lang=en&target_lang=tr&mode=diff&codec=opus&quality=draft_only"
    with client.websocket_connect(url) as ws:
        ready = ws.receive_json()
        assert ready["type"] == "session_ready"
        t0 = time.perf_counter()
        ws.send_bytes(b"\x01\x02\x03\x04")
        diff = ws.receive_json()
        elapsed_ms = (time.perf_counter() - t0) * 1000.0
        assert diff["type"] == "subtitle_diff"
        assert diff["status"] == "draft"
        assert elapsed_ms < 700.0
