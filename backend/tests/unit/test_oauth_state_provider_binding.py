"""Focused OAuth state provider-binding tests (Phase A hardening).

``decode_callback_state`` must require a provider that exactly matches the
owning service. Missing, null, empty, or the other Google integration's
provider must all fail closed, while a valid own-provider state still
decodes.
"""
from __future__ import annotations

import base64
import json
import time
import uuid

import pytest

from app.core.config import Settings
from app.core.errors import ValidationAppError
from app.core.token_crypto import EnvelopeEncryptor
from app.domains.calendar.service import CalendarService
from app.domains.gmail.service import GmailService

KEK = base64.b64encode(bytes(range(32))).decode()
USER = str(uuid.uuid4())


def _encryptor() -> EnvelopeEncryptor:
    return EnvelopeEncryptor(KEK, version="v1")


def _state(enc: EnvelopeEncryptor, payload: dict) -> str:
    blob = enc.encrypt_kek(json.dumps(payload).encode("utf-8"))
    return base64.urlsafe_b64encode(blob).decode("ascii").rstrip("=")


def _base_payload(**overrides) -> dict:
    payload = {
        "uid": USER,
        "write": False,
        "verifier": "v" * 43,
        "nonce": "n-1",
        "exp": int(time.time()) + 600,
    }
    payload.update(overrides)
    return payload


def _calendar(enc: EnvelopeEncryptor) -> CalendarService:
    return CalendarService(None, Settings(token_kek=KEK), enc, lambda: None)


def _gmail(enc: EnvelopeEncryptor) -> GmailService:
    return GmailService(None, Settings(token_kek=KEK), enc, lambda: None)


# -- missing / null / empty provider ---------------------------------------

@pytest.mark.parametrize("payload", [
    {k: v for k, v in _base_payload().items() if k != "provider"},  # missing
    _base_payload(provider=None),                                    # null
    _base_payload(provider=""),                                      # empty
])
def test_calendar_rejects_state_without_provider(payload):
    enc = _encryptor()
    with pytest.raises(ValidationAppError):
        _calendar(enc).decode_callback_state(_state(enc, payload))


@pytest.mark.parametrize("provider", [None, ""])
def test_gmail_rejects_state_without_provider(provider):
    enc = _encryptor()
    payload = _base_payload()
    if provider is None:
        payload.pop("provider", None)
    else:
        payload["provider"] = provider
    with pytest.raises(ValidationAppError):
        _gmail(enc).decode_callback_state(_state(enc, payload))


# -- cross-provider rejection ----------------------------------------------

def test_cross_provider_state_is_rejected():
    enc = _encryptor()
    calendar = _calendar(enc)
    gmail = _gmail(enc)
    calendar_state = calendar._encode_state(USER, write=False, connection_id=None,
                                            code_verifier="v" * 43)
    gmail_state = gmail._encode_state(USER, write=False, connection_id=None,
                                      code_verifier="v" * 43)
    # A Calendar state cannot be spent on the Gmail service, and vice versa.
    with pytest.raises(ValidationAppError):
        gmail.decode_callback_state(calendar_state)
    with pytest.raises(ValidationAppError):
        calendar.decode_callback_state(gmail_state)


# -- valid own-provider state still decodes --------------------------------

def test_valid_own_provider_state_still_decodes():
    enc = _encryptor()
    calendar = _calendar(enc)
    gmail = _gmail(enc)
    cal_payload = calendar.decode_callback_state(
        calendar._encode_state(USER, write=False, connection_id=None,
                               code_verifier="v" * 43))
    gmail_payload = gmail.decode_callback_state(
        gmail._encode_state(USER, write=False, connection_id=None,
                            code_verifier="v" * 43))
    assert cal_payload["provider"] == "google_calendar"
    assert gmail_payload["provider"] == "google_gmail"
    assert cal_payload["uid"] == USER and gmail_payload["uid"] == USER
