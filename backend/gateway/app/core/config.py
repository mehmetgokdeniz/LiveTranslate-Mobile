"""Gateway runtime configuration validated via pydantic-settings (docs/02_TRD Sec. 6)."""

from functools import lru_cache
from typing import Literal

from pydantic import Field, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class GatewaySettings(BaseSettings):
    """Fail-fast validated environment settings synced 1:1 with .env.example."""

    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

    app_env: Literal["development", "staging", "production"] = "development"
    auth_mode: Literal["cloud", "self_hosted"] = "cloud"
    log_level: str = "INFO"

    database_url: str = "sqlite+aiosqlite:///:memory:"
    redis_url: str = "redis://localhost:6379/0"

    jwt_secret_key: str = Field(
        default="dev-only-insecure-secret-key-replace-in-production-0000000000000000",
        min_length=32,
    )
    jwt_access_ttl_seconds: int = Field(default=900, ge=60, le=3600)
    jwt_refresh_ttl_seconds: int = Field(default=2_592_000, ge=3600)

    google_oauth_client_id: str = ""
    google_play_package_name: str = "com.livetranslate.mobile"
    google_play_service_account_json: str = ""
    google_pubsub_audience: str = ""
    self_hosted_api_key: str = ""
    metrics_scrape_token: str = ""

    trust_proxy_headers: bool = False
    trusted_proxy_ips: str = "127.0.0.1,::1"

    wlk_asr_backend: Literal["simulstreaming", "qwen3_asr_causal"] = "simulstreaming"
    hybrid_llm_enabled: bool = True

    cors_allowed_origins: str = "http://localhost:3000"

    @property
    def cors_origin_list(self) -> list[str]:
        return [origin.strip() for origin in self.cors_allowed_origins.split(",") if origin.strip()]

    @property
    def trusted_proxy_ip_set(self) -> frozenset[str]:
        return frozenset(ip.strip() for ip in self.trusted_proxy_ips.split(",") if ip.strip())

    @model_validator(mode="after")
    def validate_production_hardening(self) -> "GatewaySettings":
        if self.app_env == "production" and self.auth_mode == "cloud":
            if len(self.jwt_secret_key) < 64 or "dev-only" in self.jwt_secret_key:
                raise ValueError(
                    "Production cloud mode requires a >= 64-char strong JWT_SECRET_KEY"
                )
            if not self.google_oauth_client_id:
                raise ValueError("GOOGLE_OAUTH_CLIENT_ID is mandatory in production cloud mode")
            if not self.google_pubsub_audience:
                raise ValueError("GOOGLE_PUBSUB_AUDIENCE is mandatory in production cloud mode")
            if "*" in self.cors_origin_list:
                raise ValueError("Wildcard CORS_ALLOWED_ORIGINS is forbidden in production")
        return self


@lru_cache(maxsize=1)
def get_settings() -> GatewaySettings:
    """Return cached settings instance."""
    return GatewaySettings()
