"""Thin FastAPI router for Google Play Billing verification & Pub/Sub RTDN."""

from typing import Annotated

from fastapi import APIRouter, Header, Response

from gateway.app.api.deps import (
    ConsumerPrincipalDep,
    DbSessionDep,
    PlayVerifierDep,
    PubSubVerifierDep,
    RedisDep,
    SettingsDep,
)
from gateway.app.core.rate_limit import enforce_rate_limit
from gateway.app.schemas.billing import (
    GoogleVerifyPurchaseRequest,
    GoogleVerifyPurchaseResponse,
    PubSubPushEnvelope,
)
from gateway.app.services.billing_service import BillingService
from gateway.app.services.rtdn_service import RtdnService

router = APIRouter(prefix="/api/v1/billing", tags=["billing"])


@router.post("/google/verify", response_model=GoogleVerifyPurchaseResponse)
async def verify_google_purchase(
    payload: GoogleVerifyPurchaseRequest,
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
    redis: RedisDep,
    play_verifier: PlayVerifierDep,
) -> GoogleVerifyPurchaseResponse:
    await enforce_rate_limit(
        redis=redis,
        scope="billing_verify",
        subject=str(principal.user_id),
        max_requests=10,
        window_seconds=60,
    )
    svc = BillingService(session=session, play_verifier=play_verifier)
    return await svc.verify_and_activate(user_id=principal.user_id, payload=payload)


@router.post("/google/rtdn", status_code=204)
async def google_play_rtdn(
    envelope: PubSubPushEnvelope,
    session: DbSessionDep,
    redis: RedisDep,
    settings: SettingsDep,
    play_verifier: PlayVerifierDep,
    pubsub_verifier: PubSubVerifierDep,
    authorization: Annotated[str | None, Header()] = None,
) -> Response:
    svc = RtdnService(
        session=session,
        redis=redis,
        settings=settings,
        play_verifier=play_verifier,
        pubsub_verifier=pubsub_verifier,
    )
    await svc.process_rtdn(envelope=envelope, authorization_header=authorization)
    return Response(status_code=204)
