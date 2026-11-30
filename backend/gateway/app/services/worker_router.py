"""Redis least-loaded GPU worker selection, concurrent caps, and resume_session_id ownership."""

import json
from dataclasses import dataclass
from uuid import UUID

from redis.asyncio import Redis

from livetranslate_shared.enums import SubscriptionTier

RESUME_TTL_SECONDS = 30
FREE_MAX_CONCURRENT_SESSIONS = 1
PRO_MAX_CONCURRENT_SESSIONS = 2


@dataclass(frozen=True, slots=True)
class SelectedWorker:
    """Chosen GPU worker from Redis workers:pool."""

    worker_id: str
    worker_url: str


@dataclass(frozen=True, slots=True)
class ResumedSessionRecord:
    """Verified resume state stored in Redis for 30 s reconnect grace window."""

    worker_id: str
    worker_url: str
    user_id: str
    last_utt_id: int


class WorkerRouterError(Exception):
    """Typed WebSocket routing error carrying canonical WS close code & reason."""

    def __init__(self, ws_code: int, code: str, message: str) -> None:
        super().__init__(message)
        self.ws_code = ws_code
        self.code = code
        self.message = message


class WorkerRouter:
    """Coordinates GPU worker pool selection, per-user concurrency caps, and resume routing."""

    def __init__(self, redis: Redis) -> None:
        self._redis = redis

    async def select_least_loaded_worker(self) -> SelectedWorker:
        raw_entries: dict[bytes | str, bytes | str] = await self._redis.hgetall("workers:pool")
        best: tuple[float, SelectedWorker] | None = None
        for raw_key, raw_val in raw_entries.items():
            worker_id = raw_key.decode("utf-8") if isinstance(raw_key, bytes) else str(raw_key)
            val_str = raw_val.decode("utf-8") if isinstance(raw_val, bytes) else str(raw_val)
            data = json.loads(val_str)
            if bool(data.get("draining", False)):
                continue
            active = int(data.get("active_sessions", 0))
            cap = max(1, int(data.get("max_sessions", 1)))
            if active >= cap:
                continue
            ratio = active / cap
            candidate = SelectedWorker(
                worker_id=worker_id,
                worker_url=str(data.get("worker_url", "ws://worker:8001/v1/stream")),
            )
            if best is None or ratio < best[0]:
                best = (ratio, candidate)

        if best is None:
            raise WorkerRouterError(
                ws_code=4503,
                code="GPU_CAPACITY_UNAVAILABLE",
                message="Translation servers are currently busy. Retrying shortly...",
            )
        return best[1]

    async def acquire_session_slot(
        self, *, user_id: UUID, session_id: str, tier: SubscriptionTier
    ) -> None:
        key = f"user:{user_id}:active_sessions"
        cap = (
            PRO_MAX_CONCURRENT_SESSIONS
            if tier == SubscriptionTier.PRO
            else FREE_MAX_CONCURRENT_SESSIONS
        )
        current: int = await self._redis.scard(key)
        if current >= cap:
            raise WorkerRouterError(
                ws_code=4009,
                code="CONCURRENT_SESSION_LIMIT",
                message="Another live translation session is already active on your account.",
            )
        await self._redis.sadd(key, session_id)
        await self._redis.expire(key, 3600)

    async def release_session_slot(self, *, user_id: UUID, session_id: str) -> None:
        key = f"user:{user_id}:active_sessions"
        await self._redis.srem(key, session_id)

    async def save_resume_record(
        self,
        *,
        resume_session_id: str,
        user_id: UUID,
        worker_id: str,
        worker_url: str,
        last_utt_id: int,
        ttl_seconds: int = RESUME_TTL_SECONDS,
    ) -> None:
        key = f"session:resume:{resume_session_id}"
        payload = json.dumps(
            {
                "worker_id": worker_id,
                "worker_url": worker_url,
                "user_id": str(user_id),
                "last_utt_id": last_utt_id,
            }
        )
        await self._redis.set(key, payload, ex=ttl_seconds)

    async def claim_resume_record(
        self, *, resume_session_id: str, authenticated_user_id: UUID
    ) -> ResumedSessionRecord:
        key = f"session:resume:{resume_session_id}"
        raw = await self._redis.get(key)
        if raw is None:
            raise WorkerRouterError(
                ws_code=4010,
                code="RESUME_SESSION_EXPIRED",
                message="Previous session expired; starting a fresh translation stream.",
            )
        raw_str = raw.decode("utf-8") if isinstance(raw, bytes) else str(raw)
        data = json.loads(raw_str)
        owner_id = str(data.get("user_id", ""))
        if owner_id != str(authenticated_user_id):
            raise WorkerRouterError(
                ws_code=4001,
                code="AUTH_UNAUTHORIZED",
                message="Your session has expired. Please sign in again.",
            )
        await self._redis.delete(key)
        return ResumedSessionRecord(
            worker_id=str(data["worker_id"]),
            worker_url=str(data["worker_url"]),
            user_id=owner_id,
            last_utt_id=int(data.get("last_utt_id", 1)),
        )
