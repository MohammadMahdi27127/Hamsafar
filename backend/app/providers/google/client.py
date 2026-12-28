"""Google Calendar provider boundary (Phase 6, blocked config B-06).

The service layer depends only on the ``GoogleCalendarClient`` protocol
here; the deterministic fake in tests implements the same protocol, so
no test ever touches the real Google API or a real account. The HTTP
implementation is used only when server environment configuration
(GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET / GOOGLE_REDIRECT_URI) exists;
credentials are never invented or shipped in the repo.

Error codes are normalized (never raw provider payloads, never tokens):
``invalid_grant`` (reauthorization required), ``unauthorized``,
``not_found``, ``etag_conflict`` (HTTP 412), ``sync_token_invalid``
(HTTP 410), ``rate_limited``, ``unavailable``, ``protocol``.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Protocol, runtime_checkable

import httpx

GOOGLE_API_BASE = "https://www.googleapis.com/calendar/v3"
GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token"
GOOGLE_REVOKE_URL = "https://oauth2.googleapis.com/revoke"
GOOGLE_USERINFO_URL = "https://openidconnect.googleapis.com/v1/userinfo"
GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"

SCOPE_READONLY = "https://www.googleapis.com/auth/calendar.readonly"
SCOPE_WRITE = "https://www.googleapis.com/auth/calendar"
SCOPE_OPENID = "openid"
SCOPE_EMAIL = "email"


class GoogleApiError(Exception):
    def __init__(self, code: str, message: str, *, retryable: bool = False):
        super().__init__(message)
        self.code = code
        self.retryable = retryable


@dataclass(frozen=True)
class TokenResult:
    access_token: str
    refresh_token: str | None
    expires_in: int
    scopes: list[str] = field(default_factory=list)


@dataclass(frozen=True)
class EventPage:
    items: list[dict]
    next_page_token: str | None = None
    next_sync_token: str | None = None


@runtime_checkable
class GoogleCalendarClient(Protocol):
    async def exchange_code(self, *, code: str, code_verifier: str, redirect_uri: str) -> TokenResult: ...
    async def refresh_access_token(self, *, refresh_token: str) -> TokenResult: ...
    async def revoke_token(self, *, token: str) -> None: ...
    async def get_userinfo(self, *, access_token: str) -> dict: ...
    async def list_calendars(self, *, access_token: str) -> list[dict]: ...
    async def list_events(self, *, access_token: str, calendar_id: str,
                          sync_token: str | None = None, page_token: str | None = None,
                          time_min: str | None = None,
                          private_extended_property: str | None = None) -> EventPage: ...
    async def get_events(self, *, access_token: str, calendar_id: str,
                         time_min: str, time_max: str,
                         page_token: str | None = None,
                         max_results: int = 50,
                         search_query: str | None = None) -> EventPage: ...
    async def create_event(self, *, access_token: str, calendar_id: str, body: dict) -> dict: ...
    async def update_event(self, *, access_token: str, calendar_id: str, event_id: str,
                           etag: str | None, body: dict) -> dict: ...
    async def delete_event(self, *, access_token: str, calendar_id: str, event_id: str,
                           etag: str | None) -> None: ...
    async def get_free_busy(self, *, access_token: str, time_min: str, time_max: str,
                             calendar_ids: list[str]) -> dict: ...
    async def patch_event(self, *, access_token: str, calendar_id: str, event_id: str,
                          etag: str | None, body: dict) -> dict: ...


def _map_status(status: int, payload: dict | None) -> GoogleApiError:
    if status == 400 and payload and "invalid_grant" in str(payload.get("error", "")):
        return GoogleApiError("invalid_grant", "grant is invalid or revoked; reauthorization required")
    if status == 401:
        return GoogleApiError("unauthorized", "access token rejected")
    if status == 404:
        return GoogleApiError("not_found", "remote resource not found")
    if status == 410:
        return GoogleApiError("sync_token_invalid", "sync token expired; full sync required")
    if status == 412:
        return GoogleApiError("etag_conflict", "remote resource changed (ETag mismatch)")
    if status == 429:
        return GoogleApiError("rate_limited", "provider rate limit", retryable=True)
    if status >= 500:
        return GoogleApiError("unavailable", "provider unavailable", retryable=True)
    return GoogleApiError("protocol", f"unexpected provider status {status}")


class GoogleHttpCalendarClient:
    """Real Google API transport. Constructed only with configured
    credentials; tokens travel in Authorization headers / token POSTs
    and are never logged."""

    def __init__(self, *, client_id: str, client_secret: str, timeout: float = 30.0):
        self._client_id = client_id
        self._client_secret = client_secret
        self._timeout = timeout

    def _client(self) -> httpx.AsyncClient:
        return httpx.AsyncClient(timeout=self._timeout, follow_redirects=False)

    async def _token_post(self, data: dict) -> TokenResult:
        data = {**data, "client_id": self._client_id, "client_secret": self._client_secret}
        try:
            async with self._client() as client:
                resp = await client.post(GOOGLE_TOKEN_URL, data=data)
        except httpx.HTTPError as exc:
            raise GoogleApiError("unavailable", "token endpoint unreachable", retryable=True) from exc
        payload = resp.json() if resp.headers.get("content-type", "").startswith("application/json") else {}
        if resp.status_code != 200:
            raise _map_status(resp.status_code, payload)
        if not payload.get("access_token"):
            raise GoogleApiError("protocol", "token response missing access_token")
        return TokenResult(
            access_token=str(payload["access_token"]),
            refresh_token=payload.get("refresh_token"),
            expires_in=int(payload.get("expires_in", 3600)),
            scopes=str(payload.get("scope", "")).split(),
        )

    async def exchange_code(self, *, code, code_verifier, redirect_uri) -> TokenResult:
        return await self._token_post({
            "grant_type": "authorization_code", "code": code,
            "code_verifier": code_verifier, "redirect_uri": redirect_uri,
        })

    async def refresh_access_token(self, *, refresh_token) -> TokenResult:
        return await self._token_post({"grant_type": "refresh_token", "refresh_token": refresh_token})

    async def revoke_token(self, *, token) -> None:
        try:
            async with self._client() as client:
                resp = await client.post(GOOGLE_REVOKE_URL, data={"token": token})
        except httpx.HTTPError as exc:
            raise GoogleApiError("unavailable", "revoke endpoint unreachable", retryable=True) from exc
        if resp.status_code not in (200, 204):
            raise _map_status(resp.status_code, {})

    async def _request(self, method, url, *, access_token, params=None, json_body=None, etag=None) -> httpx.Response:
        headers = {"Authorization": f"Bearer {access_token}"}
        if etag:
            headers["If-Match"] = etag
        try:
            async with self._client() as client:
                resp = await client.request(method, url, params=params, json=json_body, headers=headers)
        except httpx.HTTPError as exc:
            raise GoogleApiError("unavailable", "calendar endpoint unreachable", retryable=True) from exc
        if resp.status_code >= 400:
            payload = {}
            try:
                payload = resp.json()
            except ValueError:
                pass
            raise _map_status(resp.status_code, payload if isinstance(payload, dict) else {})
        return resp

    async def get_userinfo(self, *, access_token) -> dict:
        resp = await self._request("GET", GOOGLE_USERINFO_URL, access_token=access_token)
        return resp.json()

    async def list_calendars(self, *, access_token) -> list[dict]:
        items: list[dict] = []
        page_token = None
        while True:
            params = {"pageToken": page_token} if page_token else {}
            resp = await self._request("GET", f"{GOOGLE_API_BASE}/users/me/calendarList",
                                       access_token=access_token, params=params)
            payload = resp.json()
            items.extend(payload.get("items", []))
            page_token = payload.get("nextPageToken")
            if not page_token:
                return items

    async def list_events(self, *, access_token, calendar_id, sync_token=None,
                          page_token=None, time_min=None, private_extended_property=None) -> EventPage:
        params: dict[str, str] = {"singleEvents": "true"}
        if sync_token:
            params["syncToken"] = sync_token
        elif page_token:
            params["pageToken"] = page_token
        if time_min and not sync_token:
            params["timeMin"] = time_min
        if private_extended_property:
            params["privateExtendedProperty"] = private_extended_property
        resp = await self._request(
            "GET", f"{GOOGLE_API_BASE}/calendars/{calendar_id}/events",
            access_token=access_token, params=params)
        payload = resp.json()
        return EventPage(
            items=list(payload.get("items", [])),
            next_page_token=payload.get("nextPageToken"),
            next_sync_token=payload.get("nextSyncToken"),
        )

    async def create_event(self, *, access_token, calendar_id, body) -> dict:
        resp = await self._request(
            "POST", f"{GOOGLE_API_BASE}/calendars/{calendar_id}/events",
            access_token=access_token, json_body=body)
        return resp.json()

    async def update_event(self, *, access_token, calendar_id, event_id, etag, body) -> dict:
        resp = await self._request(
            "PUT", f"{GOOGLE_API_BASE}/calendars/{calendar_id}/events/{event_id}",
            access_token=access_token, json_body=body, etag=etag)
        return resp.json()

    async def delete_event(self, *, access_token, calendar_id, event_id, etag) -> None:
        await self._request(
            "DELETE", f"{GOOGLE_API_BASE}/calendars/{calendar_id}/events/{event_id}",
            access_token=access_token, etag=etag)

    async def get_events(self, *, access_token: str, calendar_id: str,
                         time_min: str, time_max: str,
                         page_token: str | None = None,
                         max_results: int = 50,
                         search_query: str | None = None) -> EventPage:
        params: dict[str, str | int] = {
            "singleEvents": "true",
            "orderBy": "startTime",
            "timeMin": time_min,
            "timeMax": time_max,
            "maxResults": max_results,
        }
        if page_token:
            params["pageToken"] = page_token
        if search_query:
            params["q"] = search_query
        resp = await self._request(
            "GET", f"{GOOGLE_API_BASE}/calendars/{calendar_id}/events",
            access_token=access_token, params=params)
        payload = resp.json()
        return EventPage(
            items=list(payload.get("items", [])),
            next_page_token=payload.get("nextPageToken"),
            next_sync_token=payload.get("nextSyncToken"),
        )

    async def get_free_busy(self, *, access_token: str, time_min: str, time_max: str,
                             calendar_ids: list[str]) -> dict:
        body = {
            "timeMin": time_min,
            "timeMax": time_max,
            "timeZone": "UTC",
            "items": [{"id": cid} for cid in calendar_ids],
        }
        resp = await self._request(
            "POST", "https://www.googleapis.com/calendar/v3/freeBusy",
            access_token=access_token, json_body=body)
        payload = resp.json()
        return payload.get("calendars", {})

    async def patch_event(self, *, access_token: str, calendar_id: str, event_id: str,
                          etag: str | None, body: dict) -> dict:
        resp = await self._request(
            "PATCH", f"{GOOGLE_API_BASE}/calendars/{calendar_id}/events/{event_id}",
            access_token=access_token, json_body=body, etag=etag)
        return resp.json()
