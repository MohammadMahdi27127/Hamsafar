from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    database_url: str = "sqlite:///./hamsafar_telemetry.db"
    admin_token: str = ""
    max_events_per_request: int = 100
    max_request_bytes: int = 256_000

    model_config = SettingsConfigDict(env_file=".env", env_prefix="HAMSAFAR_", extra="ignore")


settings = Settings()
