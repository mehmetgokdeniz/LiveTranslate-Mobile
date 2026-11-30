"""Canonical domain exceptions and FastAPI error handlers (docs/ERROR_CATALOG.md)."""

import logging
from uuid import uuid4

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from livetranslate_shared.protocol import ErrorDetail, ErrorEnvelope

logger = logging.getLogger("livetranslate.gateway.errors")


class AppDomainError(Exception):
    """Typed domain exception mapped directly to ERROR_CATALOG.md envelopes."""

    def __init__(
        self,
        code: str,
        message: str,
        status_code: int,
        details: dict[str, str | int | bool | None] | None = None,
        headers: dict[str, str] | None = None,
    ) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status_code = status_code
        self.details = details
        self.headers = headers


def _request_id_from(request: Request) -> str:
    req_id = getattr(request.state, "request_id", None)
    return str(req_id) if isinstance(req_id, str) and req_id else f"req_{uuid4().hex[:16]}"


def _build_error_response(
    *,
    code: str,
    message: str,
    status_code: int,
    request_id: str,
    details: dict[str, str | int | bool | None] | None = None,
    headers: dict[str, str] | None = None,
) -> JSONResponse:
    envelope = ErrorEnvelope(
        error=ErrorDetail(
            code=code,
            message=message,
            details=details,
            request_id=request_id,
        )
    )
    return JSONResponse(
        status_code=status_code,
        content=envelope.model_dump(mode="json"),
        headers=headers,
    )


def register_exception_handlers(app: FastAPI) -> None:
    """Attach canonical ERROR_CATALOG.md exception handlers to the FastAPI app."""

    @app.exception_handler(AppDomainError)
    async def handle_domain_error(request: Request, exc: AppDomainError) -> JSONResponse:
        return _build_error_response(
            code=exc.code,
            message=exc.message,
            status_code=exc.status_code,
            request_id=_request_id_from(request),
            details=exc.details,
            headers=exc.headers,
        )

    @app.exception_handler(RequestValidationError)
    async def handle_validation_error(
        request: Request,
        exc: RequestValidationError,
    ) -> JSONResponse:
        field_details: dict[str, str | int | bool | None] = {}
        for err in exc.errors()[:10]:
            loc = ".".join(str(part) for part in err.get("loc", ()))
            field_details[loc or "body"] = str(err.get("msg", "Invalid value"))
        return _build_error_response(
            code="VALIDATION_ERROR",
            message="Some input values are invalid.",
            status_code=422,
            request_id=_request_id_from(request),
            details=field_details,
        )

    @app.exception_handler(Exception)
    async def handle_unexpected_error(request: Request, exc: Exception) -> JSONResponse:
        request_id = _request_id_from(request)
        logger.exception("Unhandled gateway exception request_id=%s", request_id, exc_info=exc)
        return _build_error_response(
            code="INTERNAL_SERVER_ERROR",
            message="An unexpected server error occurred.",
            status_code=500,
            request_id=request_id,
        )
