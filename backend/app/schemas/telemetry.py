from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, StringConstraints
from typing_extensions import Annotated

SafeKey = Annotated[str, StringConstraints(pattern=r"^[a-zA-Z0-9_-]{1,96}$", max_length=96)]


class InstallationRegistration(BaseModel):
    model_config = ConfigDict(extra="forbid")
    installation_id: UUID
    installation_token: Annotated[str, StringConstraints(min_length=40, max_length=128, pattern=r"^[A-Za-z0-9_-]+$")]
    app_version: Annotated[str, StringConstraints(min_length=1, max_length=40)]
    platform: Literal["android"] = "android"


class TelemetryEventIn(BaseModel):
    model_config = ConfigDict(extra="forbid")
    event_id: UUID
    session_id: Annotated[str, StringConstraints(min_length=1, max_length=64)]
    kind: Literal["usage", "diagnostic", "performance"]
    hub: SafeKey
    action: SafeKey
    source: SafeKey
    code: SafeKey | None = None
    severity: Literal["info", "warning", "error", "critical"] | None = None
    metric_value: int | None = Field(default=None, ge=0, le=86_400_000)
    app_version: Annotated[str, StringConstraints(min_length=1, max_length=40)]
    webview_version: Annotated[str, StringConstraints(max_length=40)] | None = None
    android_api_level: int = Field(ge=26, le=100)
    network_type: Literal["wifi", "cellular", "ethernet", "offline", "other", "unknown"]
    occurred_at_ms: int = Field(ge=0, le=9_999_999_999_999)


class TelemetryBatch(BaseModel):
    model_config = ConfigDict(extra="forbid")
    events: list[TelemetryEventIn] = Field(min_length=1, max_length=100)
