"""Phone-number normalisation for Iranian mobile numbers.

Canonical representation: E.164 with the ``+98`` prefix (e.g.
``+989121234567``).  Conversion rules are intentionally narrow: only
formats that are unambiguously an Iranian mobile number are accepted.

The normaliser is isolated so international support can be added later
without touching authentication or identity logic.

>>> normalize_phone_number("+989121234567")
'+989121234567'
>>> normalize_phone_number("09121234567")
'+989121234567'
>>> normalize_phone_number("۰۹۱۲۱۲۳۴۵۶۷")
'+989121234567'
"""
from __future__ import annotations

import re

from app.core.errors import ValidationAppError

# ───── Persian / Arabic digit maps ──────────────────────────────────────────
_PERSIAN_DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹", "0123456789")
_ARABIC_DIGITS = str.maketrans("٠١٢٣٤٥٦٧٨٩", "0123456789")

# Canonical Iranian mobile prefix pattern: 09[0-9]{9}
_NATIONAL_MOBILE_RE = re.compile(r"^09[0-9]{9}$")

# Valid national operators – 2nd digit after '9' in E.164 form is in this set.
# 10,11,12,13,14,15,16,17,18,19,21,22,30,32,33,35,36,37,38,39,10,
# We use a loose structural check instead of a strict operator list so the
# code doesn't break when new operator codes are assigned.
_E164_IRAN_MOBILE_RE = re.compile(r"^\+98[0-9]{10}$")

# Faraz expects the recipient in the national format: "09..."
_NATIONAL_FORMAT_RE = re.compile(r"^09[0-9]{9}$")


def _transliterate(raw: str) -> str:
    """Replace Persian and Arabic digits with ASCII digits."""
    return raw.translate(_PERSIAN_DIGITS).translate(_ARABIC_DIGITS)


def normalize_phone_number(raw: str) -> str:
    """Return the canonical E.164 representation of an Iranian mobile number.

    Accepts:
    - ``09XXXXXXXXX``      (national format, 11 digits)
    - ``9XXXXXXXXX``       (national without leading zero, 10 digits)
    - ``+989XXXXXXXXX``    (E.164, 13 characters)
    - ``00989XXXXXXXXX``   (IDD prefix 0098)
    - ``989XXXXXXXXX``     (without + or 00, 12 digits)
    - Persian/Arabic digit equivalents of any of the above.

    Raises :class:`ValidationAppError` for anything else.
    """
    # Normalise whitespace, separators, and digit scripts.
    cleaned = _transliterate(raw.strip())
    cleaned = re.sub(r"[\s\-\(\)\.]+", "", cleaned)

    if not cleaned:
        _reject(raw)

    # Strip country prefix to get a 10-digit national subscriber number
    # (without the leading zero) for validation.
    if cleaned.startswith("+98"):
        national = cleaned[3:]          # +98XXXXXXXXXX → XXXXXXXXXX (10 digits)
    elif cleaned.startswith("0098"):
        national = cleaned[4:]          # 0098XXXXXXXXXX → XXXXXXXXXX
    elif cleaned.startswith("98") and len(cleaned) == 12:
        national = cleaned[2:]          # 98XXXXXXXXXX → XXXXXXXXXX
    elif cleaned.startswith("0"):
        national = cleaned[1:]          # 09XXXXXXXXX → 9XXXXXXXXX
    else:
        national = cleaned              # 9XXXXXXXXX (10 digits)

    # Iranian mobile: starts with 9, followed by 9 more digits (10 total).
    if not re.match(r"^9[0-9]{9}$", national):
        _reject(raw)

    return f"+98{national}"


def phone_to_national_format(e164: str) -> str:
    """Convert a canonical E.164 Iranian mobile to the national ``09...`` format.

    Used when sending SMS through Faraz, which expects the national format.
    """
    if not e164.startswith("+98") or len(e164) != 13:
        raise ValueError(f"Invalid canonical E.164 Iranian mobile: {e164!r}")
    return "0" + e164[3:]


def _reject(raw: str) -> None:
    raise ValidationAppError(
        "phone_number must be a valid Iranian mobile number "
        "(e.g. 09121234567 or +989121234567).",
        details=[{"field": "phone_number", "type": "format"}],
    )


def mask_phone(e164: str) -> str:
    """Return a masked representation safe for logging (e.g. ``+98912***4567``)."""
    if len(e164) < 7:
        return "***"
    return e164[:6] + "***" + e164[-4:]
