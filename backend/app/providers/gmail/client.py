"""Gmail provider boundary (Phase 6).

The service layer depends only on the ``GoogleGmailClient`` protocol here;
the deterministic fake in tests implements the same protocol, so no test
ever touches the real Google API or a real account. The HTTP
implementation is used only when server environment configuration
(GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET / GOOGLE_REDIRECT_URI) exists;
credentials are never invented or shipped in the repo.

Error codes are normalized (never raw provider payloads, never tokens):
``invalid_grant`` (reauthorization required), ``unauthorized``,
``not_found``, ``history_expired`` (HTTP 404 on history.list => the stored
historyId is too old and a controlled resync is required),
``rate_limited``, ``unavailable``, ``protocol``.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Protocol, runtime_checkable

import httpx

GOOGLE_GMAIL_API_BASE = "https://gmail.googleapis.com/gmail/v1"
GOOGLE_GMAIL_TOKEN_URL = "https://oauth2.googleapis.com/token"
GOOGLE_GMAIL_REVOKE_URL = "https://oauth2.googleapis.com/revoke"
GOOGLE_GMAIL_USERINFO_URL = "https://openidconnect.googleapis.com/v1/userinfo"
GOOGLE_GMAIL_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"

SCOPE_GMAIL_READONLY = "https://www.googleapis.com/auth/gmail.readonly"
SCOPE_GMAIL_MODIFY = "https://www.googleapis.com/auth/gmail.modify"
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
class MessagePage:
    items: list[dict]
    next_page_token: str | None = None


@dataclass(frozen=True)
class HistoryPage:
    items: list[dict]
    history_id: str | None = None
    next_page_token: str | None = None


@runtime_checkable
class GoogleGmailClient(Protocol):
    async def exchange_code(self, *, code: str, code_verifier: str, redirect_uri: str) -> TokenResult: ...
    async def refresh_access_token(self, *, refresh_token: str) -> TokenResult: ...
    async def revoke_token(self, *, token: str) -> None: ...
    async def get_userinfo(self, *, access_token: str) -> dict: ...
    async def get_profile(self, *, access_token: str) -> dict: ...
    async def list_messages(self, *, access_token: str, page_token: str | None = None,
                            include_spam_trash: bool = False,
                            query: str | None = None) -> MessagePage: ...
    async def get_message(self, *, access_token: str, message_id: str,
                          format: str = "metadata") -> dict: ...
    async def list_history(self, *, access_token: str, start_history_id: str,
                           page_token: str | None = None) -> HistoryPage: ...
    async def get_thread(self, *, access_token: str, thread_id: str,
                         format: str = "metadata") -> dict: ...
    async def modify_message(self, *, access_token: str, message_id: str,
                             add_label_ids: list[str] | None = None,
                             remove_label_ids: list[str] | None = None) -> dict: ...


def _map_status(status: int, payload: dict | None) -> GoogleApiError:
    if status == 400 and payload and "invalid_grant" in str(payload.get("error", "")):
        return GoogleApiError("invalid_grant", "grant is invalid or revoked; reauthorization required")
    if status == 401:
        return GoogleApiError("unauthorized", "access token rejected")
    if status == 404:
        return GoogleApiError("not_found", "remote resource not found")
    if status == 429:
        return GoogleApiError("rate_limited", "provider rate limit", retryable=True)
    if status >= 500:
        return GoogleApiError("unavailable", "provider unavailable", retryable=True)
    return GoogleApiError("protocol", f"unexpected provider status {status}")


class GoogleHttpGmailClient:
    """Real Gmail API transport. Constructed only with configured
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
                resp = await client.post(GOOGLE_GMAIL_TOKEN_URL, data=data)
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
                resp = await client.post(GOOGLE_GMAIL_REVOKE_URL, data={"token": token})
        except httpx.HTTPError as exc:
            raise GoogleApiError("unavailable", "revoke endpoint unreachable", retryable=True) from exc
        if resp.status_code not in (200, 204):
            raise _map_status(resp.status_code, {})

    async def _request(self, method, url, *, access_token, params=None,
                       json_body=None) -> httpx.Response:
        headers = {"Authorization": f"Bearer {access_token}"}
        try:
            async with self._client() as client:
                resp = await client.request(
                    method, url, params=params, json=json_body, headers=headers
                )
        except httpx.HTTPError as exc:
            raise GoogleApiError("unavailable", "gmail endpoint unreachable", retryable=True) from exc
        if resp.status_code >= 400:
            payload = {}
            try:
                payload = resp.json()
            except ValueError:
                pass
            raise _map_status(resp.status_code, payload if isinstance(payload, dict) else {})
        return resp

    async def get_userinfo(self, *, access_token) -> dict:
        resp = await self._request("GET", GOOGLE_GMAIL_USERINFO_URL, access_token=access_token)
        return resp.json()

    async def get_profile(self, *, access_token) -> dict:
        resp = await self._request("GET", f"{GOOGLE_GMAIL_API_BASE}/users/me/profile", access_token=access_token)
        return resp.json()

    async def list_messages(self, *, access_token: str, page_token: str | None = None,
                            include_spam_trash: bool = False,
                            query: str | None = None) -> MessagePage:
        params: dict[str, str] = {"maxResults": "500"}
        if page_token:
            params["pageToken"] = page_token
        if query:
            params["q"] = query
        if not include_spam_trash:
            params["includeSpamTrash"] = "false"
        resp = await self._request("GET", f"{GOOGLE_GMAIL_API_BASE}/users/me/messages",
                                   access_token=access_token, params=params)
        payload = resp.json()
        return MessagePage(items=list(payload.get("messages", [])),
                           next_page_token=payload.get("nextPageToken"))

    async def get_message(self, *, access_token: str, message_id: str,
                          format: str = "metadata") -> dict:
        resp = await self._request(
            "GET", f"{GOOGLE_GMAIL_API_BASE}/users/me/messages/{message_id}",
            access_token=access_token, params={"format": format})
        return resp.json()

    async def list_history(self, *, access_token: str, start_history_id: str,
                           page_token: str | None = None) -> HistoryPage:
        params: dict[str, str] = {"startHistoryId": start_history_id}
        if page_token:
            params["pageToken"] = page_token
        try:
            resp = await self._request("GET", f"{GOOGLE_GMAIL_API_BASE}/users/me/history",
                                       access_token=access_token, params=params)
        except GoogleApiError as exc:
            # history.list answers 404 when the stored historyId is older than
            # the server's retention window: that is a controlled-resync
            # signal, not a generic not-found.
            if exc.code == "not_found":
                raise GoogleApiError(
                    "history_expired",
                    "stored historyId is too old; a full resync is required") from exc
            raise
        payload = resp.json()
        return HistoryPage(items=list(payload.get("history", [])),
                           history_id=payload.get("historyId"),
                           next_page_token=payload.get("nextPageToken"))

    async def get_thread(self, *, access_token: str, thread_id: str,
                         format: str = "metadata") -> dict:
        resp = await self._request(
            "GET", f"{GOOGLE_GMAIL_API_BASE}/users/me/threads/{thread_id}",
            access_token=access_token, params={"format": format})
        return resp.json()

    async def modify_message(self, *, access_token: str, message_id: str,
                             add_label_ids: list[str] | None = None,
                             remove_label_ids: list[str] | None = None) -> dict:
        body = {
            "addLabelIds": list(add_label_ids or []),
            "removeLabelIds": list(remove_label_ids or []),
        }
        resp = await self._request(
            "POST", f"{GOOGLE_GMAIL_API_BASE}/users/me/messages/{message_id}/modify",
            access_token=access_token, json_body=body)
        return resp.json()
