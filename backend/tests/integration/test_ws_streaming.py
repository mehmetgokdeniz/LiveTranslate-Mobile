"""Integration tests for /v1/stream WS proxy, Hybrid LLM, Quota Debits, Resume & Self-Hosted."""

import json
from datetime import UTC, datetime

import httpx
import pytest
from fakeredis.aioredis import FakeRedis
from fastapi.testclient import TestClient
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker
from starlette.websockets import WebSocketDisconnect

from gateway.app.core.config import GatewaySettings
from gateway.app.main import create_app
from gateway.app.services.quota_service import QuotaService
from gateway.app.services.stream_bridge import InProcessWorkerBridgeFactory
from livetranslate_shared.enums import SubscriptionTier, UserRole
from tests.factories import FakeGoogleTokenVerifier, auth_headers_for, create_user_with_quota
from worker.app.asr_pipeline import AsrStepOutput
from worker.app.config import WorkerSettings
from worker.app.hybrid_translator import HybridTranslator
from worker.app.main import create_worker_app
from worker.app.opus_decoder import PCM16_FRAME_BYTES, OpusDecodeError


class _StubOpusDecoder:
    def decode_frame(self, opus_packet: bytes) -> bytes:
        if opus_packet == b"BAD":
            raise OpusDecodeError("corrupt frame")
        return b"\x01\x00" * (PCM16_FRAME_BYTES // 2)


class _StubAsrEngine:
    def __init__(self, source_lang: str, target_lang: str) -> None:
        self._source_lang = source_lang
        self._target_lang = target_lang
        self._count = 0

    async def process_pcm_frame(self, pcm16_frame: bytes) -> AsrStepOutput | None:
        _ = pcm16_frame
        self._count += 1
        if self._count == 1:
            return AsrStepOutput(
                source_text="Look at the architecture",
                draft_translation="Mimariye bakın",
                is_utterance_complete=False,
                speaker="S1",
                detected_lang="en",
            )
        return None

    async def flush_utterance(self) -> AsrStepOutput | None:
        if self._count == 0:
            return None
        self._count = 0
        return AsrStepOutput(
            source_text="Look at the architecture.",
            draft_translation="Mimariye bakın.",
            is_utterance_complete=True,
            speaker="S1",
            detected_lang="en",
        )


def _make_mock_hybrid() -> HybridTranslator:
    def handler(_request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            200,
            json={"choices": [{"message": {"content": "Mimariye yakından bakın."}}]},
        )

    return HybridTranslator(
        base_url="http://mock-llm/v1",
        api_key="EMPTY",
        model="Qwen/Qwen2.5-7B-Instruct",
        timeout_ms=1000,
        http_client=httpx.AsyncClient(transport=httpx.MockTransport(handler)),
    )


async def _seed_worker(redis: FakeRedis, worker_id: str = "gpu-worker-1") -> None:
    await redis.hset(
        "workers:pool",
        worker_id,
        json.dumps(
            {
                "worker_url": "ws://worker:8001/v1/stream",
                "active_sessions": 0,
                "max_sessions": 8,
                "gpu_vram_used_mb": 4096,
                "draining": False,
                "last_heartbeat_at": datetime.now(UTC).isoformat(),
            }
        ),
    )


async def test_cloud_pro_hybrid_stream_debits_exact_speech_seconds_and_resumes(
    test_settings: GatewaySettings,
    db_session_factory: async_sessionmaker[AsyncSession],
    fake_redis: FakeRedis,
) -> None:
    await _seed_worker(fake_redis)
    async with db_session_factory() as session:
        pro_user = await create_user_with_quota(
            session,
            email="ws-pro@example.com",
            role=UserRole.USER_PRO,
            tier=SubscriptionTier.PRO,
            remaining_seconds=100,
        )
        other_user = await create_user_with_quota(
            session, email="other@example.com", role=UserRole.USER_PRO, tier=SubscriptionTier.PRO
        )

    bridge = InProcessWorkerBridgeFactory(
        asr_factory=_StubAsrEngine,
        decoder_factory=_StubOpusDecoder,
        hybrid_translator=_make_mock_hybrid(),
    )
    app = create_app(
        settings=test_settings,
        session_factory=db_session_factory,
        redis_client=fake_redis,
        google_verifier=FakeGoogleTokenVerifier(),
        worker_bridge_factory=bridge,
    )
    headers = auth_headers_for(pro_user, test_settings)
    url = "/v1/stream?source_lang=auto&target_lang=tr&mode=diff&codec=opus&quality=hybrid"

    with TestClient(app) as tc:
        with tc.websocket_connect(url, headers=headers) as ws:
            ready = ws.receive_json()
            assert ready["type"] == "session_ready"
            assert ready["effective_quality"] == "hybrid"
            assert ready["remaining_seconds"] == 100
            resume_id = ready["resume_session_id"]

            ws.send_json(
                {
                    "type": "session_config",
                    "glossary_terms": [{"source_term": "sharding", "target_term": "parçalama"}],
                }
            )
            ws.send_json({"type": "ping", "client_ts": 1732750115000})
            pong = ws.receive_json()
            assert pong["type"] == "pong"

            # Send 50 valid 20 ms frames (= exact 1 second of speech)
            ws.send_bytes(b"\x01" * 40)
            draft = ws.receive_json()
            assert draft["type"] == "subtitle_diff"
            assert draft["utt_id"] == 1
            assert draft["status"] == "draft"
            for _ in range(49):
                ws.send_bytes(b"\x01" * 40)

            ws.send_json({"type": "vad_pause", "client_ts": 1732750116000})
            final = ws.receive_json()
            assert final["status"] == "final"
            assert final["utt_id"] == 1
            assert final["polished_by_llm"] is True
            assert final["tr"] == "Mimariye yakından bakın."

        # Cross-tenant hijack of resume_session_id MUST reject with 4001 AUTH_UNAUTHORIZED
        other_headers = auth_headers_for(other_user, test_settings)
        with (
            pytest.raises(WebSocketDisconnect) as exc_hijack,
            tc.websocket_connect(f"{url}&resume_session_id={resume_id}", headers=other_headers),
        ):
            pass
        assert exc_hijack.value.code == 4001

        # Owner resumes cleanly and preserves monotonic utt_id == 2
        with tc.websocket_connect(f"{url}&resume_session_id={resume_id}", headers=headers) as ws2:
            ready2 = ws2.receive_json()
            assert ready2["resumed"] is True
            assert ready2["remaining_seconds"] == 99
            ws2.send_bytes(b"\x01" * 40)
            draft2 = ws2.receive_json()
            assert draft2["utt_id"] == 2

    # 50 frames (1 s) in session 1 + 1 frame (ceil -> 1 s) in session 2 = 2 s debited -> 98 s left
    async with db_session_factory() as session:
        profile = await QuotaService(session).get_profile(user_id=pro_user.id)
    assert profile.quota.remaining_seconds == 98


async def test_free_downgrade_quota_exhaustion_and_concurrent_cap(
    test_settings: GatewaySettings,
    db_session_factory: async_sessionmaker[AsyncSession],
    fake_redis: FakeRedis,
) -> None:
    await _seed_worker(fake_redis)
    async with db_session_factory() as session:
        free_user = await create_user_with_quota(
            session,
            email="ws-free@example.com",
            role=UserRole.USER_FREE,
            tier=SubscriptionTier.FREE,
            remaining_seconds=1,
        )

    bridge = InProcessWorkerBridgeFactory(
        asr_factory=_StubAsrEngine, decoder_factory=_StubOpusDecoder
    )
    app = create_app(
        settings=test_settings,
        session_factory=db_session_factory,
        redis_client=fake_redis,
        google_verifier=FakeGoogleTokenVerifier(),
        worker_bridge_factory=bridge,
    )
    headers = auth_headers_for(free_user, test_settings)
    url = "/v1/stream?source_lang=en&target_lang=tr&mode=diff&codec=opus&quality=hybrid"

    with TestClient(app) as tc:
        # Invalid target_lang=auto -> 4000
        with (
            pytest.raises(WebSocketDisconnect) as exc_bad,
            tc.websocket_connect(
                "/v1/stream?source_lang=auto&target_lang=auto&mode=diff&codec=opus", headers=headers
            ),
        ):
            pass
        assert exc_bad.value.code == 4000

        with tc.websocket_connect(url, headers=headers) as ws:
            ready = ws.receive_json()
            assert ready["effective_quality"] == "draft_only"
            warn = ws.receive_json()
            assert warn["type"] == "warning"
            assert warn["code"] == "QUALITY_DOWNGRADED_TO_DRAFT"

            # Second concurrent session for USER_FREE -> 4009 CONCURRENT_SESSION_LIMIT
            with (
                pytest.raises(WebSocketDisconnect) as exc_cap,
                tc.websocket_connect(url, headers=headers),
            ):
                pass
            assert exc_cap.value.code == 4009

            # Send 50 valid frames (= 1 s) -> drains 1 s remaining quota -> 4002 QUOTA_EXHAUSTED
            ws.send_bytes(b"\x01" * 40)
            _ = ws.receive_json()  # draft
            for _ in range(49):
                ws.send_bytes(b"\x01" * 40)
            q_upd = ws.receive_json()
            assert q_upd["type"] == "quota_update"
            assert q_upd["remaining_seconds"] == 0
            err = ws.receive_json()
            assert err["type"] == "error"
            assert err["code"] == "QUOTA_EXHAUSTED"

        # New handshake at 0 remaining seconds -> rejected immediately with 4002
        with (
            pytest.raises(WebSocketDisconnect) as exc_zero,
            tc.websocket_connect(url, headers=headers),
        ):
            pass
        assert exc_zero.value.code == 4002


def test_standalone_self_hosted_worker_api_key_and_corrupt_opus_close() -> None:
    cfg = WorkerSettings(
        auth_mode="self_hosted",
        self_hosted_api_key="my-secret-home-gpu-key",
        hybrid_llm_enabled=False,
        wlk_max_concurrent_sessions=2,
    )
    worker_app = create_worker_app(
        settings=cfg,
        asr_factory=_StubAsrEngine,
        decoder_factory=_StubOpusDecoder,
    )
    url = "/v1/stream?source_lang=auto&target_lang=tr&mode=diff&codec=opus&quality=draft_only"

    with TestClient(worker_app) as tc:
        health = tc.get("/health")
        assert health.status_code == 200
        assert health.json()["mode"] == "self_hosted"

        # Wrong API key -> 4001
        with (
            pytest.raises(WebSocketDisconnect) as exc_unauth,
            tc.websocket_connect(url, headers={"Authorization": "Bearer wrong-key"}),
        ):
            pass
        assert exc_unauth.value.code == 4001

        # Valid key -> remaining_seconds is null & 5 corrupt Opus packets close with 4003
        with tc.websocket_connect(
            url, headers={"Authorization": "Bearer my-secret-home-gpu-key"}
        ) as ws:
            ready = ws.receive_json()
            assert ready["remaining_seconds"] is None
            for _ in range(5):
                ws.send_bytes(b"BAD")
            err = ws.receive_json()
            assert err["code"] == "AUDIO_FRAME_DECODE_ERROR"
