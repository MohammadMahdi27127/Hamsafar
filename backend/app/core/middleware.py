"""HTTP middleware foundation: request correlation IDs.

Accepts a caller X-Request-ID only if it is short printable ASCII without
spaces; otherwise generates one. The id is stored on request.state, bound
to the logging context var, and echoed on every response. It is a
correlation aid only — never an identity or credential.
"""
import re, uuid
from starlette.middleware.base import BaseHTTPMiddleware
from starlette.requests import Request
from starlette.responses import Response

from app.core.logging import request_id_var

_SAFE_ID = re.compile(r"^[A-Za-z0-9._-]{1,128}$")
HEADER = "X-Request-ID"

def resolve_request_id(request: Request) -> str:
    candidate = request.headers.get(HEADER, "")
    return candidate if _SAFE_ID.match(candidate) else uuid.uuid4().hex

class RequestCorrelationMiddleware(BaseHTTPMiddleware):
    async def dispatch(self, request: Request, call_next) -> Response:
        request_id = resolve_request_id(request)
        request.state.request_id = request_id
        token = request_id_var.set(request_id)
        try:
            response = await call_next(request)
        finally:
            request_id_var.reset(token)
        response.headers[HEADER] = request_id
        return response
