"""Strict Pydantic v2 DTOs for Google Play Billing & Pub/Sub RTDN webhooks."""

from datetime import datetime
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field

from livetranslate_shared.enums import SubscriptionTier


class StrictBillingModel(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)


class GoogleVerifyPurchaseRequest(StrictBillingModel):
    product_id: str = Field(min_length=1, max_length=100)
    purchase_token: str = Field(min_length=10, max_length=512)
    package_name: Literal["com.livetranslate.mobile"]


class GoogleVerifyPurchaseResponse(StrictBillingModel):
    subscription_tier: SubscriptionTier
    expires_at: datetime
    remaining_seconds: int = Field(ge=0)
    upgrade_bonus_seconds: int = Field(ge=0)


class PubSubMessageDto(BaseModel):
    model_config = ConfigDict(extra="ignore", populate_by_name=True)

    data: str = Field(min_length=1)
    message_id: str = Field(alias="messageId", min_length=1, max_length=256)
    publish_time: str | None = Field(default=None, alias="publishTime")


class PubSubPushEnvelope(BaseModel):
    model_config = ConfigDict(extra="ignore")

    message: PubSubMessageDto
    subscription: str | None = None
