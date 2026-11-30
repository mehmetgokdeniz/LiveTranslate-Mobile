"""100% branch coverage unit tests for speech-active quota & bandwidth formulas (PRD Sec. 5)."""

import pytest

from livetranslate_shared.quota_math import (
    FREE_CYCLE_ALLOWANCE_SECONDS,
    PRO_CYCLE_ALLOWANCE_SECONDS,
    compute_actual_debit,
    compute_final_flush_debit,
    compute_mid_session_debit,
    compute_remaining_balance,
    compute_total_session_seconds,
    compute_upgrade_bonus,
    estimate_opus_mb_per_hour,
)


def test_zero_speech_session_debits_zero() -> None:
    mid = compute_mid_session_debit(0)
    assert mid.debited_seconds == 0
    assert mid.billed_frames == 0
    assert mid.remainder_frames == 0
    assert compute_final_flush_debit(0) == 0
    assert compute_total_session_seconds(0) == 0


def test_exact_ten_second_clip_500_frames() -> None:
    mid = compute_mid_session_debit(500)
    assert mid.debited_seconds == 10
    assert mid.billed_frames == 500
    assert mid.remainder_frames == 0
    assert compute_final_flush_debit(mid.remainder_frames) == 0
    assert compute_total_session_seconds(500) == 10


def test_fractional_tail_501_frames_zero_double_rounding() -> None:
    mid = compute_mid_session_debit(501)
    assert mid.debited_seconds == 10
    assert mid.billed_frames == 500
    assert mid.remainder_frames == 1
    close_debit = compute_final_flush_debit(mid.remainder_frames)
    assert close_debit == 1
    assert mid.debited_seconds + close_debit == 11
    assert compute_total_session_seconds(501) == 11


def test_sixty_minute_video_with_35_percent_silence() -> None:
    # 2,340 speech-active seconds = 117,000 valid 20ms frames
    assert compute_total_session_seconds(117_000) == 2_340


def test_mid_cycle_free_to_pro_upgrade_bonus_worked_example() -> None:
    assert FREE_CYCLE_ALLOWANCE_SECONDS == 1_800
    assert PRO_CYCLE_ALLOWANCE_SECONDS == 36_000
    bonus = compute_upgrade_bonus(current_balance_seconds=600)
    assert bonus == 35_400
    assert 600 + bonus == 36_000


def test_upgrade_bonus_never_negative_when_above_allowance() -> None:
    assert compute_upgrade_bonus(current_balance_seconds=36_000) == 0
    assert compute_upgrade_bonus(current_balance_seconds=40_000) == 0


def test_remaining_balance_and_actual_debit_floor_at_zero() -> None:
    assert compute_remaining_balance(100, 30) == 70
    assert compute_remaining_balance(20, 30) == 0
    assert compute_actual_debit(20, 30) == (20, 0)
    assert compute_actual_debit(100, 30) == (30, 70)


def test_opus_hourly_bandwidth_worked_examples() -> None:
    assert estimate_opus_mb_per_hour(1.0) == 9.0
    assert estimate_opus_mb_per_hour(0.65) == 5.85
    assert estimate_opus_mb_per_hour(0.0) == 0.0


@pytest.mark.parametrize(
    "fn,args",
    [
        (compute_mid_session_debit, (-1,)),
        (compute_final_flush_debit, (-1,)),
        (compute_remaining_balance, (-1, 0)),
        (compute_remaining_balance, (10, -1)),
        (compute_actual_debit, (-1, 5)),
        (compute_actual_debit, (10, -5)),
        (compute_upgrade_bonus, (-1,)),
        (estimate_opus_mb_per_hour, (-0.01,)),
        (estimate_opus_mb_per_hour, (1.01,)),
    ],
)
def test_negative_or_out_of_bounds_inputs_raise_value_error(fn, args) -> None:
    with pytest.raises(ValueError):
        fn(*args)
