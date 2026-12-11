"""Shared error-handling structure.

Defines the stable error envelope shape from Architecture §25/API design
(code/message/request_id/details, retryable). No domain error codes are
invented yet; endpoint-specific codes belong to contract phase C-02.
"""
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from fastapi.exceptions import RequestValidationError

def error_envelope(code: str, message: str, request_id: str | None, *, retryable: bool = False) -> dict:
    return {"error": {"code": code, "message": message, "details": [], "retryable": retryable, "request_id": request_id}}

def register_error_handlers(app: FastAPI) -> None:
    @app.exception_handler(RequestValidationError)
    async def _validation_handler(request: Request, exc: RequestValidationError) -> JSONResponse:
        rid = request.headers.get("X-Request-ID")
        return JSONResponse(status_code=422, content=error_envelope("VALIDATION_ERROR", "Request validation failed.", rid))
