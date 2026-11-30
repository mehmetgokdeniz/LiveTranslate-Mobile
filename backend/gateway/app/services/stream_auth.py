"""Handshake parameter validation and Cloud/Self-Hosted admission control for /v1/stream."""

import hmac
from dataclasses import dataclass
from typing import Literal

from fastapi import WebSocket
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from gateway.app.core.config import GatewaySettings
from gateway.app.core.errors import AppDomainError
from gateway.app.core.security import AccessTokenClaims, decode_access_token
from gateway.app.services.quota_service import QuotaService
from livetranslate_shared.enums import SubscriptionTier


@dataclass(frozen=True, slots=True)
class StreamHandshakeParams:
    source_lang: str
    target_lang: str
    quality: Literal["draft_only", "hybrid"]
    resume_session_id: str | None


@dataclass(frozen=True, slots=True)
class AdmittedStream:
    params: StreamHandshakeParams
    principal: AccessTokenClaims | None
    effective_quality: Literal["draft_only", "hybrid"]
    remaining_seconds: int | None
    downgraded_to_draft: bool


class StreamAdmissionError(Exception):
    """Rejection before ws.accept() carrying canonical WS close code & reason."""

    def __init__(self, ws_code: int, reason: str) -> None:
        super().__init__(reason)
        self.ws_code = ws_code
        self.reason = reason


def parse_handshake_params(ws: WebSocket) -> StreamHandshakeParams:
    """Validate mandatory query params or raise 4000 INVALID_STREAM_PARAMS."""
    source_lang = ws.query_params.get("source_lang", "auto")
    target_lang = ws.query_params.get("target_lang", "")
    mode = ws.query_params.get("mode", "")
    codec = ws.query_params.get("codec", "")
    quality_raw = ws.query_params.get("quality", "draft_only")
    resume_id = ws.query_params.get("resume_session_id") or None
    if (
        not target_lang
        or target_lang == "auto"
        or mode != "diff"
        or codec != "opus"
        or quality_raw not in ("draft_only", "hybrid")
    ):
        raise StreamAdmissionError(4000, "INVALID_STREAM_PARAMS")
    quality: Literal["draft_only", "hybrid"] = "hybrid" if quality_raw == "hybrid" else "draft_only"
    return StreamHandshakeParams(source_lang, target_lang, quality, resume_id)


async def admit_stream(
    *,
    ws: WebSocket,
    settings: GatewaySettings,
    session_factory: async_sessionmaker[AsyncSession],
) -> AdmittedStream:
    """Authenticate, check quota/tier entitlement, or verify optional Self-Hosted API key."""
    params = parse_handshake_params(ws)
    auth_header = ws.headers.get("authorization", "")
    bearer = (
        auth_header.removeprefix("Bearer ").strip() if auth_header.startswith("Bearer ") else ""
    )

    if settings.auth_mode != "cloud":
        if settings.self_hosted_api_key and not hmac.compare_digest(
            bearer, settings.self_hosted_api_key
        ):
            raise StreamAdmissionError(4001, "AUTH_UNAUTHORIZED")
        return AdmittedStream(
            params=params,
            principal=None,
            effective_quality=params.quality,
            remaining_seconds=None,
            downgraded_to_draft=False,
        )

    if not bearer:
        raise StreamAdmissionError(4001, "AUTH_UNAUTHORIZED")
    try:
        principal = decode_access_token(bearer, settings)
    except AppDomainError as exc:
        raise StreamAdmissionError(4001, "AUTH_UNAUTHORIZED") from exc

    async with session_factory() as db:
        profile = await QuotaService(db).get_profile(user_id=principal.user_id)
    remaining = profile.quota.remaining_seconds
    if remaining <= 0:
        raise StreamAdmissionError(4002, "QUOTA_EXHAUSTED")

    downgraded = profile.subscription_tier != SubscriptionTier.PRO and params.quality == "hybrid"
    effective_quality: Literal["draft_only", "hybrid"] = (
        "draft_only" if downgraded else params.quality
    )
    return AdmittedStream(
        params=params,
        principal=principal,
        effective_quality=effective_quality,
        remaining_seconds=remaining,
        downgraded_to_draft=downgraded,
    )
