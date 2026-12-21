"""Storage API endpoints (Phase 4, authenticated and tenant-scoped)."""
from __future__ import annotations

import uuid
from urllib.parse import quote

from fastapi import APIRouter, Depends, File, Form, Header, Query, UploadFile, status
from fastapi.responses import StreamingResponse

from app.api.v1.deps import get_storage_service
from app.core.errors import ValidationAppError
from app.core.security import require_authenticated_identity
from app.domains.storage.service import StorageService

router = APIRouter(prefix="/storage", tags=["storage"])
_UPLOAD_CHUNK = 1024 * 1024


def _identity_user_id(identity) -> uuid.UUID:
    raw = identity.get("user_id") if isinstance(identity, dict) else getattr(identity, "user_id")
    try:
        return uuid.UUID(str(raw))
    except (TypeError, ValueError) as exc:
        from app.core.errors import UnauthenticatedError
        raise UnauthenticatedError("Authenticated identity is invalid.") from exc


async def _upload_chunks(upload: UploadFile):
    """Yield actual multipart file bytes chunk-by-chunk without buffering all."""
    try:
        while True:
            chunk = await upload.read(_UPLOAD_CHUNK)
            if not chunk:
                break
            yield chunk
    finally:
        try:
            await upload.close()
        except Exception:  # noqa: BLE001 - best-effort resource release
            pass


async def _stream_chunks(stream):
    try:
        async for chunk in stream:
            yield chunk
    finally:
        close = getattr(stream, "aclose", None)
        if close is not None:
            try:
                await close()
            except Exception:  # noqa: BLE001
                pass


@router.get("")
async def list_storage_objects(
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
    limit: int = Query(default=30, ge=1, le=100),
    offset: int = Query(default=0, ge=0),
):
    user_id = _identity_user_id(identity)
    return await service.list_objects(user_id, limit=limit, offset=offset)


@router.get("/usage")
async def get_storage_usage(
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
):
    user_id = _identity_user_id(identity)
    return await service.get_usage(user_id)


@router.post("/upload", status_code=status.HTTP_201_CREATED)
async def upload_storage_object(
    file: UploadFile = File(...),
    checksum_sha256: str | None = Form(default=None),
    content_type: str | None = Form(default=None),
    idempotency_key: str | None = Header(default=None, alias="Idempotency-Key"),
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
):
    if file is None or not getattr(file, "filename", None):
        raise ValidationAppError("A file is required.")
    user_id = _identity_user_id(identity)
    size_hint = getattr(file, "size", None)
    if not isinstance(size_hint, int) or size_hint < 0:
        size_hint = None
    try:
        return await service.upload_file(
            user_id=user_id,
            stream=_upload_chunks(file),
            filename=file.filename,
            content_type=content_type or getattr(file, "content_type", None),
            checksum_sha256=checksum_sha256,
            idempotency_key=idempotency_key,
            size_hint=size_hint,
        )
    finally:
        try:
            await file.close()
        except Exception:  # noqa: BLE001
            pass


@router.get("/{object_id}/download")
async def download_storage_object_content(
    object_id: uuid.UUID,
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
):
    user_id = _identity_user_id(identity)
    result = await service.open_download(user_id, object_id)
    filename = result.get("original_name") or "download"
    headers = {
        "Content-Disposition": f"attachment; filename*=UTF-8''{quote(filename)}",
        "X-Content-Type-Options": "nosniff",
        "Content-Length": str(result["size_bytes"]),
    }
    if result.get("checksum_sha256"):
        headers["ETag"] = f"\"{result['checksum_sha256']}\""
    return StreamingResponse(
        _stream_chunks(result["stream"]),
        media_type=result.get("mime_type") or "application/octet-stream",
        headers=headers,
    )


@router.get("/{object_id}")
async def get_storage_object(
    object_id: uuid.UUID,
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
):
    user_id = _identity_user_id(identity)
    return await service.get_object(user_id, object_id)


@router.delete("/{object_id}")
async def delete_storage_object(
    object_id: uuid.UUID,
    identity=Depends(require_authenticated_identity),
    service: StorageService = Depends(get_storage_service),
):
    user_id = _identity_user_id(identity)
    return await service.delete_object(user_id, object_id)
