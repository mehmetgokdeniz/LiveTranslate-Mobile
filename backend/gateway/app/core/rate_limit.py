"""Redis sliding-window rate limiter matching docs/02_TRD Section 2.2."""

import time
from uuid import uuid4

from redis.asyncio import Redis

from gateway.app.core.errors import AppDomainError


async def enforce_rate_limit(
    *,
    redis: Redis,
    scope: str,
    subject: str,
    max_requests: int,
    window_seconds: int,
) -> None:
    """Enforce a Redis ZSET sliding-window rate limit or raise 429 RATE_LIMIT_EXCEEDED."""
    now_ms = int(time.time() * 1000)
    window_start_ms = now_ms - (window_seconds * 1000)
    key = f"ratelimit:{scope}:{subject}"
    member = f"{now_ms}:{uuid4().hex[:8]}"

    pipe = redis.pipeline(transaction=True)
    pipe.zremrangebyscore(key, 0, window_start_ms)
    pipe.zcard(key)
    pipe.zadd(key, {member: now_ms})
    pipe.expire(key, window_seconds + 1)
    results = await pipe.execute()

    current_count = int(results[1])
    if current_count >= max_requests:
        await redis.zrem(key, member)
        raise AppDomainError(
            code="RATE_LIMIT_EXCEEDED",
            message="Too many requests. Please wait a moment and try again.",
            status_code=429,
            headers={"Retry-After": str(window_seconds)},
        )
