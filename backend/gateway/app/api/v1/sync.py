"""Thin FastAPI router for PRO Custom Glossaries & Opt-In Cloud Sync."""

from datetime import datetime
from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Query, Response

from gateway.app.api.deps import ConsumerPrincipalDep, DbSessionDep, RedisDep
from gateway.app.core.rate_limit import enforce_rate_limit
from gateway.app.schemas.sync import (
    CustomGlossaryDto,
    GlossaryListResponse,
    GlossaryUpsertRequest,
    SyncPullRequest,
    SyncPullResponse,
    SyncPushRequest,
    SyncPushResponse,
)
from gateway.app.services.sync_service import SyncService

router = APIRouter(prefix="/api/v1", tags=["sync"])


@router.get("/glossaries", response_model=GlossaryListResponse)
async def list_glossaries(
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
    updated_after: Annotated[datetime | None, Query()] = None,
) -> GlossaryListResponse:
    return await SyncService(session).list_glossaries(
        user_id=principal.user_id, updated_after=updated_after
    )


@router.put("/glossaries/{glossary_id}", response_model=CustomGlossaryDto)
async def upsert_glossary(
    glossary_id: UUID,
    payload: GlossaryUpsertRequest,
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
) -> CustomGlossaryDto:
    return await SyncService(session).upsert_glossary(
        user_id=principal.user_id, glossary_id=glossary_id, payload=payload
    )


@router.delete("/glossaries/{glossary_id}", status_code=204)
async def delete_glossary(
    glossary_id: UUID,
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
) -> Response:
    await SyncService(session).delete_glossary(user_id=principal.user_id, glossary_id=glossary_id)
    return Response(status_code=204)


@router.post("/sync/pull", response_model=SyncPullResponse)
async def sync_pull(
    payload: SyncPullRequest,
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
    redis: RedisDep,
) -> SyncPullResponse:
    await enforce_rate_limit(
        redis=redis,
        scope="sync",
        subject=str(principal.user_id),
        max_requests=60,
        window_seconds=60,
    )
    return await SyncService(session).pull_deltas(
        user_id=principal.user_id, since=payload.since, limit=payload.limit
    )


@router.post("/sync/push", response_model=SyncPushResponse)
async def sync_push(
    payload: SyncPushRequest,
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
    redis: RedisDep,
) -> SyncPushResponse:
    await enforce_rate_limit(
        redis=redis,
        scope="sync",
        subject=str(principal.user_id),
        max_requests=60,
        window_seconds=60,
    )
    return await SyncService(session).push_deltas(user_id=principal.user_id, payload=payload)
