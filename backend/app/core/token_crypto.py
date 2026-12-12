"""Envelope encryption for OAuth tokens (Phase 6).

Canonical rule (DATA_DICTIONARY `calendar_connections`): access/refresh
token ciphertexts are envelope-encrypted BYTEA with the key outside the
database. Design:

- a per-connection random DEK (data-encryption key) encrypts the tokens
  with AES-256-GCM (fresh random 96-bit nonce per value, prepended);
- the DEK itself is wrapped with the KEK (key-encryption key) from the
  server environment (``HAMSAFAR_TOKEN_KEK``, base64 of 32 bytes) and
  stored in ``token_dek_ciphertext`` alongside ``token_key_version``.

KEK rotation therefore only re-wraps DEKs (see ``rewrap_dek``); token
ciphertexts do not change. Plaintext tokens never touch the database,
logs, or any API response. The ``cryptography`` package is a runtime
dependency declared in pyproject.toml.
"""
from __future__ import annotations

import base64
import os

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

_NONCE_LEN = 12
_KEY_LEN = 32


class TokenCryptoError(Exception):
    """Decryption/encryption failure. Never carries plaintext or key material."""


def _decode_kek(kek_b64: str) -> bytes:
    try:
        raw = base64.b64decode(kek_b64, validate=True)
    except Exception as exc:  # noqa: BLE001 - configuration boundary
        raise TokenCryptoError("HAMSAFAR_TOKEN_KEK is not valid base64.") from exc
    if len(raw) != _KEY_LEN:
        raise TokenCryptoError("HAMSAFAR_TOKEN_KEK must decode to exactly 32 bytes.")
    return raw


def _seal(key: bytes, plaintext: bytes) -> bytes:
    nonce = os.urandom(_NONCE_LEN)
    return nonce + AESGCM(key).encrypt(nonce, plaintext, None)


def _open(key: bytes, blob: bytes) -> bytes:
    if len(blob) <= _NONCE_LEN:
        raise TokenCryptoError("ciphertext too short.")
    nonce, ciphertext = blob[:_NONCE_LEN], blob[_NONCE_LEN:]
    try:
        return AESGCM(key).decrypt(nonce, ciphertext, None)
    except InvalidTag as exc:
        raise TokenCryptoError("decryption failed (tampered or wrong key).") from exc


class EnvelopeEncryptor:
    """AES-256-GCM envelope encryption under an environment-held KEK."""

    def __init__(self, kek_b64: str, *, version: str = "v1"):
        self._kek = _decode_kek(kek_b64)
        self.version = version

    # -- DEK lifecycle -----------------------------------------------------
    def new_dek(self) -> bytes:
        return os.urandom(_KEY_LEN)

    def wrap_dek(self, dek: bytes) -> bytes:
        return _seal(self._kek, dek)

    def unwrap_dek(self, wrapped: bytes) -> bytes:
        dek = _open(self._kek, wrapped)
        if len(dek) != _KEY_LEN:
            raise TokenCryptoError("unwrapped DEK has unexpected length.")
        return dek

    def rewrap_dek(self, wrapped: bytes, new_kek_b64: str) -> bytes:
        """KEK rotation helper: unwrap with this KEK, re-wrap with another."""
        return _seal(_decode_kek(new_kek_b64), self.unwrap_dek(wrapped))

    # -- token values --------------------------------------------------------
    def encrypt_with_dek(self, dek: bytes, plaintext: str) -> bytes:
        return _seal(dek, plaintext.encode("utf-8"))

    def decrypt_with_dek(self, dek: bytes, blob: bytes) -> str:
        return _open(dek, blob).decode("utf-8")

    # -- direct KEK encryption (short-lived, non-token payloads) -------------
    def encrypt_kek(self, plaintext: bytes) -> bytes:
        return _seal(self._kek, plaintext)

    def decrypt_kek(self, blob: bytes) -> bytes:
        return _open(self._kek, blob)
