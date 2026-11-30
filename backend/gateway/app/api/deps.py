"""FastAPI dependency injection providers and Annotated RBAC authorization guards."""

from collections.abc import AsyncIterator, Callable, Coroutine
from typing import Annotated

from fastapi import Depends, Header, Request
from redis.asyncio import Redis
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker

from gateway.app.core.config import GatewaySettings
from gateway.app.core.errors import AppDomainError
from gateway.app.core.security import (
    AccessTokenClaims,
    GoogleTokenVerifier,
    decode_access_token,
)
from gateway.app.services.google_play_client import GooglePlayVerifier, PubSubOidcVerifier
from livetranslate_shared.enums import UserRole


def get_app_settings(request: Request) -> GatewaySettings:
    settings: GatewaySettings = request.app.state.settings
    return settings


def get_redis_client(request: Request) -> Redis:
    redis_client: Redis = request.app.state.redis
    return redis_client


def get_google_verifier(request: Request) -> GoogleTokenVerifier:
    verifier: GoogleTokenVerifier = request.app.state.google_verifier
    return verifier


def get_play_verifier(request: Request) -> GooglePlayVerifier:
    verifier: GooglePlayVerifier = request.app.state.play_verifier
    return verifier


def get_pubsub_verifier(request: Request) -> PubSubOidcVerifier:
    verifier: PubSubOidcVerifier = request.app.state.pubsub_verifier
    return verifier


async def get_db_session(request: Request) -> AsyncIterator[AsyncSession]:
    factory: async_sessionmaker[AsyncSession] = request.app.state.session_factory
    async with factory() as session:
        yield session


def get_client_ip(request: Request) -> str:
    peer = request.client.host if request.client else "unknown"
    settings: GatewaySettings = request.app.state.settings
    if settings.trust_proxy_headers and peer in settings.trusted_proxy_ip_set:
        forwarded = request.headers.get("X-Forwarded-For")
        if forwarded:
            return forwarded.split(",", maxsplit=1)[0].strip()
    return peer


SettingsDep = Annotated[GatewaySettings, Depends(get_app_settings)]
RedisDep = Annotated[Redis, Depends(get_redis_client)]
GoogleVerifierDep = Annotated[GoogleTokenVerifier, Depends(get_google_verifier)]
PlayVerifierDep = Annotated[GooglePlayVerifier, Depends(get_play_verifier)]
PubSubVerifierDep = Annotated[PubSubOidcVerifier, Depends(get_pubsub_verifier)]
DbSessionDep = Annotated[AsyncSession, Depends(get_db_session)]


async def get_current_principal(
    settings: SettingsDep,
    authorization: Annotated[str | None, Header()] = None,
) -> AccessTokenClaims:
    if not authorization or not authorization.startswith("Bearer "):
        raise AppDomainError(
            code="AUTH_UNAUTHORIZED",
            message="Your session has expired. Please sign in again.",
            status_code=401,
        )
    token = authorization.removeprefix("Bearer ").strip()
    return decode_access_token(token, settings)


PrincipalDep = Annotated[AccessTokenClaims, Depends(get_current_principal)]


def require_roles(
    *allowed_roles: UserRole,
) -> Callable[[PrincipalDep], Coroutine[object, object, AccessTokenClaims]]:
    async def _guard(principal: PrincipalDep) -> AccessTokenClaims:
        if principal.role not in allowed_roles:
            raise AppDomainError(
                code="AUTH_FORBIDDEN_ROLE",
                message="You do not have permission to perform this action.",
                status_code=403,
            )
        return principal

    return _guard


ConsumerPrincipalDep = Annotated[
    AccessTokenClaims,
    Depends(require_roles(UserRole.USER_FREE, UserRole.USER_PRO)),
]
AdminPrincipalDep = Annotated[
    AccessTokenClaims,
    Depends(require_roles(UserRole.ADMIN)),
]
