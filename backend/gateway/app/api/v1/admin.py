"""Thin FastAPI router for ADMIN operations (docs/02_TRD Sec. 3.4 & 09_RBAC)."""

import json
from datetime import UTC, datetime
from uuid import UUID

from fastapi import APIRouter

from gateway.app.api.deps import AdminPrincipalDep, DbSessionDep, RedisDep
from gateway.app.schemas.auth import (
    AdminQuotaAdjustmentRequest,
    AdminQuotaAdjustmentResponse,
    WorkersListResponse,
    WorkerStatusDto,
)
from gateway.app.services.quota_service import QuotaService

router = APIRouter(prefix="/api/v1/admin", tags=["admin"])


@router.get("/workers", response_model=WorkersListResponse)
async def list_workers(
    _admin: AdminPrincipalDep,
    redis: RedisDep,
) -> WorkersListResponse:
    raw_entries: dict[bytes | str, bytes | str] = await redis.hgetall("workers:pool")
    workers: list[WorkerStatusDto] = []
    for key, val in raw_entries.items():
        worker_id = key.decode("utf-8") if isinstance(key, bytes) else str(key)
        raw_json = val.decode("utf-8") if isinstance(val, bytes) else str(val)
        data = json.loads(raw_json)
        ts_raw = data.get("last_heartbeat_at")
        heartbeat = datetime.fromisoformat(str(ts_raw)) if ts_raw is not None else datetime.now(UTC)
        workers.append(
            WorkerStatusDto(
                worker_id=worker_id,
                active_sessions=int(data.get("active_sessions", 0)),
                max_sessions=max(1, int(data.get("max_sessions", 1))),
                gpu_vram_used_mb=int(data.get("gpu_vram_used_mb", 0)),
                last_heartbeat_at=heartbeat,
            )
        )
    return WorkersListResponse(workers=workers)


@router.post("/users/{user_id}/quota-adjustment", response_model=AdminQuotaAdjustmentResponse)
async def adjust_user_quota(
    user_id: UUID,
    body: AdminQuotaAdjustmentRequest,
    _admin: AdminPrincipalDep,
    session: DbSessionDep,
) -> AdminQuotaAdjustmentResponse:
    return await QuotaService(session).admin_adjust_quota(
        target_user_id=user_id,
        delta_seconds=body.delta_seconds,
        reason_note=body.reason_note,
    )
