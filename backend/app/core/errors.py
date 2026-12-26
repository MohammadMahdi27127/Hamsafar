"""Shared exception handling and the API error envelope.

Envelope: error.{code,message,details,retryable,request_id}. Only codes
established in the architecture are used (VALIDATION_ERROR,
UNAUTHENTICATED, FORBIDDEN, NOT_FOUND, CONFLICT, DEPENDENCY_UNAVAILABLE,
INTERNAL_ERROR). Endpoint-specific codes belong to contract phase C-02.
"""
import logging

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.core.logging import request_id_var

logger = logging.getLogger(__name__)
_STATUS_CODE_MAP = {
    400: "VALIDATION_ERROR", 401: "UNAUTHENTICATED", 403: "FORBIDDEN",
    404: "NOT_FOUND", 409: "CONFLICT", 422: "VALIDATION_ERROR",
    503: "DEPENDENCY_UNAVAILABLE",
}


class AppError(Exception):
    """Base for intentional, safe-to-return API errors."""

    def __init__(self, *, code: str, status_code: int, message: str, retryable: bool = False, details: list | None = None):
        super().__init__(message)
        self.code, self.status_code, self.message, self.retryable = code, status_code, message, retryable
        self.details = details or []


class ValidationAppError(AppError):
    def __init__(self, message="Request validation failed.", details=None):
        super().__init__(code="VALIDATION_ERROR", status_code=422, message=message, details=details)


class UnauthenticatedError(AppError):
    def __init__(self, message="Authentication required."):
        super().__init__(code="UNAUTHENTICATED", status_code=401, message=message)


class ForbiddenError(AppError):
    def __init__(self, message="Forbidden."):
        super().__init__(code="FORBIDDEN", status_code=403, message=message)


class NotFoundAppError(AppError):
    def __init__(self, message="Resource not found."):
        super().__init__(code="NOT_FOUND", status_code=404, message=message)


class ConflictAppError(AppError):
    def __init__(self, message="Conflict.", details=None, code="CONFLICT"):
        super().__init__(code=code, status_code=409, message=message, details=details)


class PreconditionFailedError(AppError):
    """412 — expected_version/If-Match mismatch (OPENAPI PreconditionFailed)."""

    def __init__(self, message="Precondition failed.", details=None):
        super().__init__(code="PRECONDITION_FAILED", status_code=412, message=message, details=details)


class RateLimitedError(AppError):
    """429 — OTP/public-endpoint abuse controls (OPENAPI RateLimited)."""

    def __init__(self, message="Too many requests. Please retry later.", retry_after_seconds=None):
        details = []
        if retry_after_seconds is not None:
            details = [{"field": "retry_after", "type": "seconds"}]
        super().__init__(code="RATE_LIMITED", status_code=429, message=message, retryable=True, details=details)
        self.retry_after_seconds = retry_after_seconds



class DependencyUnavailableError(AppError):
    def __init__(self, message="A required dependency is not available.", details=None):
        super().__init__(code="DEPENDENCY_UNAVAILABLE", status_code=503, message=message, details=details)
        self.retryable = True


class SmsProviderRejectedError(AppError):
    """503 — the SMS provider explicitly rejected the OTP dispatch.

    The OTP was definitely NOT sent, so the user may retry.  Provider
    internals (status codes, bodies, credentials) are never exposed.
    """

    def __init__(self, message="Could not send the verification code. Please try again shortly."):
        super().__init__(code="SMS_PROVIDER_REJECTED", status_code=503, message=message)
        self.retryable = True


def _request_id(request: Request) -> str | None:
    return getattr(request.state, "request_id", None) or request_id_var.get()


def error_envelope(code: str, message: str, request_id: str | None, *, retryable: bool = False, details: list | None = None) -> dict:
    return {"error": {"code": code, "message": message, "details": details or [],
                      "retryable": retryable, "request_id": request_id}}


def register_error_handlers(app: FastAPI) -> None:
    def respond(request, *, code, status, message, retryable=False, details=None):
        return JSONResponse(status_code=status, content=error_envelope(
            code, message, _request_id(request), retryable=retryable, details=details))

    @app.exception_handler(AppError)
    async def _app_error_handler(request: Request, exc: AppError):
        if exc.status_code >= 500:
            logger.error("app_error code=%s status=%s", exc.code, exc.status_code)
        return respond(request, code=exc.code, status=exc.status_code, message=exc.message,
                       retryable=exc.retryable, details=exc.details)

    @app.exception_handler(RequestValidationError)
    async def _validation_handler(request: Request, exc: RequestValidationError):
        # Field locations/types only — never echo submitted values (may be secrets/PII).
        details = [{"field": ".".join(str(p) for p in err.get("loc", [])), "type": err.get("type", "")}
                   for err in exc.errors()]
        return respond(request, code="VALIDATION_ERROR", status=422,
                       message="Request validation failed.", details=details)

    @app.exception_handler(StarletteHTTPException)
    async def _http_handler(request: Request, exc: StarletteHTTPException):
        return respond(request, code=_STATUS_CODE_MAP.get(exc.status_code, "INTERNAL_ERROR"),
                       status=exc.status_code, message="Request failed.")

    @app.exception_handler(Exception)
    async def _unhandled_handler(request: Request, exc: Exception):
        logger.error("unhandled_error type=%s", type(exc).__name__, exc_info=True)
        return respond(request, code="INTERNAL_ERROR", status=500, message="Internal server error.")

