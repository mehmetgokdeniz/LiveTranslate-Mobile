"""Thin FastAPI router for User Profile, Preferences, Account Deletion & Quota Ledger."""

from typing import Annotated
from uuid import UUID

from fastapi import APIRouter, Query, Response, status

from gateway.app.api.deps import (
    ConsumerPrincipalDep,
    DbSessionDep,
    PrincipalDep,
    SettingsDep,
)
from gateway.app.schemas.auth import (
    DeleteAccountRequest,
    QuotaLedgerPageResponse,
    UpdatePreferencesRequest,
    UserProfileDto,
)
from gateway.app.services.quota_service import QuotaService
from gateway.app.services.token_service import TokenLifecycleService

router = APIRouter(prefix="/api/v1", tags=["users", "quota"])


@router.get("/users/me", response_model=UserProfileDto)
async def get_me(
    principal: PrincipalDep,
    session: DbSessionDep,
) -> UserProfileDto:
    return await QuotaService(session).get_profile(user_id=principal.user_id)


@router.patch("/users/me/preferences", response_model=UserProfileDto)
async def update_my_preferences(
    body: UpdatePreferencesRequest,
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
) -> UserProfileDto:
    return await QuotaService(session).update_preferences(
        user_id=principal.user_id,
        display_name=body.display_name,
        cloud_sync_enabled=body.cloud_sync_enabled,
    )


@router.delete("/users/me", status_code=status.HTTP_204_NO_CONTENT)
async def delete_my_account(
    body: DeleteAccountRequest,
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
    settings: SettingsDep,
) -> Response:
    _ = body.confirm_text
    await TokenLifecycleService(session, settings).delete_account(user_id=principal.user_id)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/quota/ledger", response_model=QuotaLedgerPageResponse)
async def get_my_quota_ledger(
    principal: ConsumerPrincipalDep,
    session: DbSessionDep,
    limit: Annotated[int, Query(ge=1, le=100)] = 20,
    cursor: Annotated[UUID | None, Query()] = None,
) -> QuotaLedgerPageResponse:
    return await QuotaService(session).list_ledger(
        user_id=principal.user_id, limit=limit, cursor=cursor
    )
