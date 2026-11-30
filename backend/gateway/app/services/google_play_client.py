"""Google Play Developer API & Pub/Sub OIDC verification abstractions."""

import json
import time
from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path
from typing import Protocol

import httpx
import jwt

from gateway.app.core.errors import AppDomainError
from livetranslate_shared.enums import SubscriptionStatus

ANDROID_PUBLISHER_SCOPE = "https://www.googleapis.com/auth/androidpublisher"
GOOGLE_OAUTH_EXCHANGE_ENDPOINT = "https://oauth2.googleapis.com/token"


@dataclass(frozen=True, slots=True)
class VerifiedPlaySubscription:
    product_id: str
    purchase_token: str
    status: SubscriptionStatus
    starts_at: datetime
    expires_at: datetime


class GooglePlayVerifier(Protocol):
    async def verify_subscription(
        self, *, package_name: str, product_id: str, purchase_token: str
    ) -> VerifiedPlaySubscription: ...


class PubSubOidcVerifier(Protocol):
    async def verify_bearer_jwt(
        self, authorization_header: str | None, *, expected_audience: str
    ) -> None: ...


class HttpGooglePlayVerifier:
    """Production Google Play subscriptionsv2 adapter with service-account OAuth2 exchange."""

    def __init__(
        self,
        *,
        service_account_json: str = "",
        access_token_provider: str = "",
        http_transport: httpx.AsyncBaseTransport | None = None,
    ) -> None:
        self._service_account_raw = service_account_json.strip()
        self._static_bearer = access_token_provider.strip()
        self._transport = http_transport
        self._cached_token: str = ""
        self._cached_expiry: float = 0.0

    async def verify_subscription(
        self, *, package_name: str, product_id: str, purchase_token: str
    ) -> VerifiedPlaySubscription:
        bearer = await self._resolve_bearer_token()
        url = (
            "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/"
            f"{package_name}/purchases/subscriptionsv2/tokens/{purchase_token}"
        )
        try:
            async with httpx.AsyncClient(timeout=5.0, transport=self._transport) as client:
                resp = await client.get(url, headers={"Authorization": f"Bearer {bearer}"})
        except httpx.HTTPError as exc:
            raise AppDomainError(
                "EXTERNAL_SERVICE_UNAVAILABLE", "External verification unavailable.", 503
            ) from exc

        if resp.status_code != 200:
            raise AppDomainError(
                "BILLING_PURCHASE_INVALID", "We could not verify your Google Play purchase.", 400
            )
        payload = resp.json()
        line_items = payload.get("lineItems") or [{}]
        now = datetime.now(UTC)
        return VerifiedPlaySubscription(
            product_id=product_id,
            purchase_token=purchase_token,
            status=_map_play_state(str(payload.get("subscriptionState", ""))),
            starts_at=_parse_rfc3339(str(payload.get("startTime", ""))) or now,
            expires_at=_parse_rfc3339(str(line_items[0].get("expiryTime", ""))) or now,
        )

    async def _resolve_bearer_token(self) -> str:
        if self._static_bearer:
            return self._static_bearer
        now = time.time()
        if self._cached_token and now < self._cached_expiry - 60:
            return self._cached_token
        sa = _load_service_account(self._service_account_raw)
        if sa is None:
            raise AppDomainError(
                "EXTERNAL_SERVICE_UNAVAILABLE", "External verification unavailable.", 503
            )
        assertion = jwt.encode(
            {
                "iss": sa["client_email"],
                "scope": ANDROID_PUBLISHER_SCOPE,
                "aud": GOOGLE_OAUTH_EXCHANGE_ENDPOINT,
                "iat": int(now),
                "exp": int(now) + 3600,
            },
            sa["private_key"],
            algorithm="RS256",
        )
        try:
            async with httpx.AsyncClient(timeout=5.0, transport=self._transport) as client:
                resp = await client.post(
                    GOOGLE_OAUTH_EXCHANGE_ENDPOINT,
                    data={
                        "grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
                        "assertion": assertion,
                    },
                )
        except httpx.HTTPError as exc:
            raise AppDomainError(
                "EXTERNAL_SERVICE_UNAVAILABLE", "External verification unavailable.", 503
            ) from exc
        body = resp.json() if resp.status_code == 200 else {}
        token = str(body.get("access_token", ""))
        if not token:
            raise AppDomainError(
                "EXTERNAL_SERVICE_UNAVAILABLE", "External verification unavailable.", 503
            )
        self._cached_token = token
        self._cached_expiry = now + int(body.get("expires_in", 3600))
        return token


class HttpPubSubOidcVerifier:
    """Production Google Cloud Pub/Sub OIDC token verifier via tokeninfo endpoint."""

    async def verify_bearer_jwt(
        self, authorization_header: str | None, *, expected_audience: str
    ) -> None:
        if not authorization_header or not authorization_header.startswith("Bearer "):
            raise AppDomainError("AUTH_WEBHOOK_SIGNATURE_INVALID", "Invalid webhook auth.", 401)
        token = authorization_header.removeprefix("Bearer ").strip()
        try:
            async with httpx.AsyncClient(timeout=4.0) as client:
                resp = await client.get(
                    "https://oauth2.googleapis.com/tokeninfo", params={"id_token": token}
                )
        except httpx.HTTPError as exc:
            raise AppDomainError(
                "AUTH_WEBHOOK_SIGNATURE_INVALID", "Invalid webhook auth.", 401
            ) from exc
        if resp.status_code != 200:
            raise AppDomainError("AUTH_WEBHOOK_SIGNATURE_INVALID", "Invalid webhook auth.", 401)
        data = resp.json()
        if expected_audience and data.get("aud") != expected_audience:
            raise AppDomainError("AUTH_WEBHOOK_SIGNATURE_INVALID", "Invalid webhook auth.", 401)


def _load_service_account(raw_or_path: str) -> dict[str, str] | None:
    if not raw_or_path:
        return None
    try:
        text = raw_or_path if raw_or_path.startswith("{") else Path(raw_or_path).read_text("utf-8")
        data = json.loads(text)
        email, key = str(data.get("client_email", "")), str(data.get("private_key", ""))
        return {"client_email": email, "private_key": key} if email and key else None
    except Exception:
        return None


def _map_play_state(state: str) -> SubscriptionStatus:
    mapping: dict[str, SubscriptionStatus] = {
        "SUBSCRIPTION_STATE_ACTIVE": SubscriptionStatus.ACTIVE,
        "SUBSCRIPTION_STATE_IN_GRACE_PERIOD": SubscriptionStatus.GRACE_PERIOD,
        "SUBSCRIPTION_STATE_ON_HOLD": SubscriptionStatus.EXPIRED,
        "SUBSCRIPTION_STATE_CANCELED": SubscriptionStatus.CANCELED,
        "SUBSCRIPTION_STATE_EXPIRED": SubscriptionStatus.EXPIRED,
    }
    return mapping.get(state, SubscriptionStatus.REVOKED)


def _parse_rfc3339(raw: str) -> datetime | None:
    if not raw:
        return None
    try:
        return datetime.fromisoformat(raw.replace("Z", "+00:00")).astimezone(UTC)
    except ValueError:
        return None
