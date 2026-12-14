# Future file storage + API contract (design only)

Status: **pending architecture decision** — nothing below is implemented
or verified against a running server. The current Android app stores
attachment **metadata only** in local Room (`chat_attachments`) and keeps
file bytes at the picker's content URI with persisted read permission.
No file is uploaded and the chat model does not read attachments.

## Proposed endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| `POST` | `/api/v1/files` | Upload one file (`multipart/form-data`); returns stable `fileId` + metadata. |
| `GET` | `/api/v1/files/{fileId}` | Fetch metadata, or authorized content/stream. |
| `DELETE` | `/api/v1/files/{fileId}` | Delete an owned file. |
| `POST` | `/api/v1/files/{fileId}/complete` | Optional: finalize a multipart/resumable upload. |

## Server-side requirements

- Authenticate and authorize every operation; enforce per-user ownership.
- Validate declared MIME type **and** actual file signature; enforce size quotas.
- Quarantine/scan risky uploads; apply retention and orphan-upload cleanup.
- Store bytes in object storage (S3-compatible or equivalent) outside any web root.
- Keep credentials and secrets server-side only; never expose filesystem paths.
- Return opaque, stable IDs (never physical paths) and short-lived signed URLs
  or authenticated streaming for downloads.

## Android-side mapping

`AttachmentStorage` is the seam. Today `LocalUriAttachmentStorage` only
persists the picker grant. A future `RemoteAttachmentStorage` would map:

- `addPending` → `POST /api/v1/files` (dropping the local URI after a
  verified upload),
- `byConversation` → local metadata + server sync,
- remove → `DELETE /api/v1/files/{fileId}` (best effort; local row first).

`uploadStatus` in `chat_attachments` is already reserved for
`local` → `pending_upload` → `uploaded` / `failed`.

## Explicit non-goals for the current demo

- No fictional backend calls, no fake upload success.
- No claim that Arvan (or any model) analyzed an image/PDF.
- No Realtime audio streaming; voice is turn-based STT → text chat → TTS.
