"""In-process Prometheus text metrics registry for Gateway observability (OPS-04)."""

from dataclasses import dataclass


@dataclass
class GatewayMetrics:
    ws_active_sessions: int = 0
    quota_debit_errors_total: int = 0
    llm_fallback_total: int = 0
    first_word_latency_ms_last: float = 0.0

    def render_prometheus(self) -> str:
        lines = [
            "# HELP ws_active_sessions Current active WebSocket translation streams",
            "# TYPE ws_active_sessions gauge",
            f"ws_active_sessions {self.ws_active_sessions}",
            "# HELP first_word_latency_ms Last observed first-word subtitle latency in ms",
            "# TYPE first_word_latency_ms gauge",
            f"first_word_latency_ms {self.first_word_latency_ms_last:.2f}",
            "# HELP quota_debit_errors_total Total ACID quota debit errors",
            "# TYPE quota_debit_errors_total counter",
            f"quota_debit_errors_total {self.quota_debit_errors_total}",
            "# HELP llm_fallback_total Total Tier 2 LLM timeouts falling back to NLLW",
            "# TYPE llm_fallback_total counter",
            f"llm_fallback_total {self.llm_fallback_total}",
        ]
        return "\n".join(lines) + "\n"
