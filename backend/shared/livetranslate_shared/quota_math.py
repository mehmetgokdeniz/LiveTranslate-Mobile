"""Pure integer speech-active quota metering and bandwidth formulas (docs/01_PRD.md Sec. 5)."""

from dataclasses import dataclass

FRAME_DURATION_MS: int = 20
FRAMES_PER_SECOND: int = 1000 // FRAME_DURATION_MS  # 50 frames = 1,000 ms
FREE_CYCLE_ALLOWANCE_SECONDS: int = 1_800
PRO_CYCLE_ALLOWANCE_SECONDS: int = 36_000
MID_SESSION_FLUSH_INTERVAL_SECONDS: int = 30
MID_SESSION_FLUSH_FRAME_THRESHOLD: int = MID_SESSION_FLUSH_INTERVAL_SECONDS * FRAMES_PER_SECOND

PCM_16KHZ_MONO_BPS: int = 16_000 * 16
OPUS_TARGET_BPS: int = 20_000


@dataclass(frozen=True, slots=True)
class MidSessionDebitResult:
    """Result of flushing accumulated Opus speech frames mid-session without double-rounding."""

    debited_seconds: int
    billed_frames: int
    remainder_frames: int


def compute_mid_session_debit(unbilled_frames: int) -> MidSessionDebitResult:
    """Debit exact whole seconds (floor(frames / 50)) and carry remainder frames forward."""
    if unbilled_frames < 0:
        raise ValueError("unbilled_frames must be non-negative")
    debited_seconds = unbilled_frames // FRAMES_PER_SECOND
    billed_frames = debited_seconds * FRAMES_PER_SECOND
    remainder_frames = unbilled_frames % FRAMES_PER_SECOND
    return MidSessionDebitResult(
        debited_seconds=debited_seconds,
        billed_frames=billed_frames,
        remainder_frames=remainder_frames,
    )


def compute_final_flush_debit(remaining_frames: int) -> int:
    """Compute final integer seconds on session close using ceiling on active speech ms."""
    if remaining_frames < 0:
        raise ValueError("remaining_frames must be non-negative")
    if remaining_frames == 0:
        return 0
    active_ms = remaining_frames * FRAME_DURATION_MS
    return (active_ms + 999) // 1000


def compute_total_session_seconds(valid_frames: int) -> int:
    """Compute total speech-active seconds for an entire session given valid 20 ms Opus frames."""
    return compute_final_flush_debit(valid_frames)


def compute_remaining_balance(previous_seconds: int, debited_seconds: int) -> int:
    """Enforce non-negative balance floor invariant: max(0, previous - debited)."""
    if previous_seconds < 0:
        raise ValueError("previous_seconds must be non-negative")
    if debited_seconds < 0:
        raise ValueError("debited_seconds must be non-negative")
    return max(0, previous_seconds - debited_seconds)


def compute_actual_debit(previous_seconds: int, requested_debit_seconds: int) -> tuple[int, int]:
    """Return (actual_debit_seconds, new_balance_seconds) bounded by available quota."""
    if previous_seconds < 0:
        raise ValueError("previous_seconds must be non-negative")
    if requested_debit_seconds < 0:
        raise ValueError("requested_debit_seconds must be non-negative")
    actual_debit = min(previous_seconds, requested_debit_seconds)
    return actual_debit, previous_seconds - actual_debit


def compute_upgrade_bonus(current_balance_seconds: int) -> int:
    """Compute mid-cycle FREE -> PRO bonus delta: max(0, PRO_ALLOWANCE - current_balance)."""
    if current_balance_seconds < 0:
        raise ValueError("current_balance_seconds must be non-negative")
    return max(0, PRO_CYCLE_ALLOWANCE_SECONDS - current_balance_seconds)


def estimate_opus_mb_per_hour(speech_activity_ratio: float) -> float:
    """Estimate hourly MB usage at 20 kbps Opus VBR for a speech activity ratio in [0.0, 1.0]."""
    if not 0.0 <= speech_activity_ratio <= 1.0:
        raise ValueError("speech_activity_ratio must be in [0.0, 1.0]")
    base_mb_per_hour = (OPUS_TARGET_BPS * 3_600) / (8 * 1_000_000)
    return round(base_mb_per_hour * speech_activity_ratio, 4)
