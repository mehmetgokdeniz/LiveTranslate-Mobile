"""WhisperLiveKit CUDA GPU Worker runtime settings (docs/02_TRD Sec. 6)."""

from functools import lru_cache
from typing import Literal
from uuid import uuid4

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class WorkerSettings(BaseSettings):
    """Strict runtime configuration for the WhisperLiveKit GPU inference worker."""

    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

    app_env: Literal["development", "staging", "production"] = "development"
    auth_mode: Literal["cloud", "self_hosted"] = "cloud"
    worker_id: str = Field(default_factory=lambda: f"wlk-{uuid4().hex[:8]}")
    worker_public_ws_url: str = "ws://worker:8001/v1/stream"
    redis_url: str = "redis://redis:6379/0"
    self_hosted_api_key: str = ""

    wlk_asr_backend: Literal["simulstreaming", "qwen3_asr_causal"] = "simulstreaming"
    wlk_whisper_model: str = "large-v3-turbo"
    wlk_max_concurrent_sessions: int = Field(default=2, ge=1, le=64)
    nllw_enabled: bool = True

    hybrid_llm_enabled: bool = True
    openai_compat_base_url: str = "http://vllm:8001/v1"
    openai_compat_api_key: str = "EMPTY"
    openai_compat_model: str = "Qwen/Qwen2.5-7B-Instruct"
    hybrid_llm_timeout_ms: int = Field(default=2500, ge=200, le=5000)


@lru_cache(maxsize=1)
def get_worker_settings() -> WorkerSettings:
    return WorkerSettings()
