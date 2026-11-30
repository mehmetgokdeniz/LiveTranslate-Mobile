"""Strict Pydantic v2 REST DTOs for Auth, Users, Quota, Admin, and Health (docs/02_TRD)."""

from datetime import datetime
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, EmailStr, Field

from livetranslate_shared.enums import QuotaLedgerReason, SubscriptionTier, UserRole


class StrictApiModel(BaseModel):
    """Base API DTO enforcing strict types and forbidding unknown properties."""

    model_config = ConfigDict(extra="forbid", strict=True)


class StrictInputModel(BaseModel):
    """Base JSON request DTO allowing ISO/Email parsing while forbidding unknown fields."""

    model_config = ConfigDict(extra="forbid")


class RegisterRequest(StrictInputModel):
    email: EmailStr
    password: str = Field(min_length=10, max_length=128)
    display_name: str = Field(min_length=1, max_length=80)


class LoginRequest(StrictInputModel):
    email: EmailStr
    password: str = Field(min_length=1, max_length=128)


class GoogleAuthRequest(StrictInputModel):
    google_id_token: str = Field(min_length=20, max_length=4096)


class RefreshRequest(StrictInputModel):
    refresh_token: str = Field(min_length=32, max_length=256)


class LogoutRequest(StrictInputModel):
    refresh_token: str = Field(min_length=32, max_length=256)


class DeleteAccountRequest(StrictInputModel):
    confirm_text: Literal["DELETE"]


class UpdatePreferencesRequest(StrictInputModel):
    display_name: str | None = Field(default=None, min_length=1, max_length=80)
    cloud_sync_enabled: bool | None = None


class QuotaSummaryDto(StrictApiModel):
    remaining_seconds: int = Field(ge=0)
    cycle_allowance_seconds: int = Field(gt=0)
    cycle_start_at: datetime
    cycle_end_at: datetime


class UserProfileDto(StrictApiModel):
    id: UUID
    email: str
    display_name: str
    role: UserRole
    subscription_tier: SubscriptionTier
    cloud_sync_enabled: bool
    quota: QuotaSummaryDto


class AuthTokensResponse(StrictApiModel):
    access_token: str
    refresh_token: str
    expires_in: int = Field(gt=0)
    user: UserProfileDto


class RefreshTokensResponse(StrictApiModel):
    access_token: str
    refresh_token: str
    expires_in: int = Field(gt=0)


class QuotaLedgerEntryDto(StrictApiModel):
    id: UUID
    session_id: UUID | None
    delta_seconds: int
    balance_after_seconds: int = Field(ge=0)
    reason: QuotaLedgerReason
    note: str | None
    created_at: datetime


class QuotaLedgerPageResponse(StrictApiModel):
    items: list[QuotaLedgerEntryDto]
    next_cursor: UUID | None


class AdminQuotaAdjustmentRequest(StrictInputModel):
    delta_seconds: int = Field(ge=-36_000, le=360_000)
    reason_note: str = Field(min_length=5, max_length=200)


class AdminQuotaAdjustmentResponse(StrictApiModel):
    user_id: UUID
    new_balance_seconds: int = Field(ge=0)
    ledger_entry_id: UUID


class WorkerStatusDto(StrictApiModel):
    worker_id: str
    active_sessions: int = Field(ge=0)
    max_sessions: int = Field(gt=0)
    gpu_vram_used_mb: int = Field(ge=0)
    last_heartbeat_at: datetime


class WorkersListResponse(StrictApiModel):
    workers: list[WorkerStatusDto]


class HealthResponse(StrictApiModel):
    status: Literal["ok"] = "ok"
    mode: Literal["cloud", "self_hosted"]
    version: str
    asr_engine: str
    hybrid_llm_available: bool
