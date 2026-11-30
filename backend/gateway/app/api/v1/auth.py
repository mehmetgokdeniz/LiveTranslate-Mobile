"""Thin FastAPI router for Cloud Authentication endpoints (docs/02_TRD Sec. 3.1)."""

from fastapi import APIRouter, Request, Response, status

from gateway.app.api.deps import (
    DbSessionDep,
    GoogleVerifierDep,
    PrincipalDep,
    RedisDep,
    SettingsDep,
    get_client_ip,
)
from gateway.app.core.rate_limit import enforce_rate_limit
from gateway.app.schemas.auth import (
    AuthTokensResponse,
    GoogleAuthRequest,
    LoginRequest,
    LogoutRequest,
    RefreshRequest,
    RefreshTokensResponse,
    RegisterRequest,
)
from gateway.app.services.auth_service import AuthService
from gateway.app.services.token_service import TokenLifecycleService

router = APIRouter(prefix="/api/v1/auth", tags=["auth"])


@router.post("/register", response_model=AuthTokensResponse, status_code=status.HTTP_201_CREATED)
async def register(
    body: RegisterRequest,
    request: Request,
    session: DbSessionDep,
    redis: RedisDep,
    settings: SettingsDep,
    google_verifier: GoogleVerifierDep,
) -> AuthTokensResponse:
    await enforce_rate_limit(
        redis=redis,
        scope="auth_register",
        subject=get_client_ip(request),
        max_requests=10,
        window_seconds=900,
    )
    svc = AuthService(session, settings, google_verifier)
    return await svc.register_email(
        email=str(body.email), password=body.password, display_name=body.display_name
    )


@router.post("/login", response_model=AuthTokensResponse)
async def login(
    body: LoginRequest,
    request: Request,
    session: DbSessionDep,
    redis: RedisDep,
    settings: SettingsDep,
    google_verifier: GoogleVerifierDep,
) -> AuthTokensResponse:
    await enforce_rate_limit(
        redis=redis,
        scope="auth_login",
        subject=get_client_ip(request),
        max_requests=10,
        window_seconds=900,
    )
    svc = AuthService(session, settings, google_verifier)
    return await svc.login_email(email=str(body.email), password=body.password)


@router.post("/google", response_model=AuthTokensResponse)
async def google_sign_in(
    body: GoogleAuthRequest,
    request: Request,
    session: DbSessionDep,
    redis: RedisDep,
    settings: SettingsDep,
    google_verifier: GoogleVerifierDep,
) -> AuthTokensResponse:
    await enforce_rate_limit(
        redis=redis,
        scope="auth_google",
        subject=get_client_ip(request),
        max_requests=20,
        window_seconds=900,
    )
    svc = AuthService(session, settings, google_verifier)
    return await svc.authenticate_google(google_id_token=body.google_id_token)


@router.post("/refresh", response_model=RefreshTokensResponse)
async def refresh_tokens(
    body: RefreshRequest,
    request: Request,
    session: DbSessionDep,
    redis: RedisDep,
    settings: SettingsDep,
) -> RefreshTokensResponse:
    await enforce_rate_limit(
        redis=redis,
        scope="auth_refresh",
        subject=get_client_ip(request),
        max_requests=30,
        window_seconds=60,
    )
    return await TokenLifecycleService(session, settings).rotate_refresh_token(
        raw_refresh_token=body.refresh_token
    )


@router.post("/logout", status_code=status.HTTP_204_NO_CONTENT)
async def logout(
    body: LogoutRequest,
    principal: PrincipalDep,
    session: DbSessionDep,
    settings: SettingsDep,
) -> Response:
    await TokenLifecycleService(session, settings).logout(
        user_id=principal.user_id, raw_refresh_token=body.refresh_token
    )
    return Response(status_code=status.HTTP_204_NO_CONTENT)
