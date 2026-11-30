"""Opus binary frame decoder (16 kHz mono 20 ms -> 640-byte PCM16) with strict bounds."""

from typing import Protocol

from livetranslate_shared.protocol import MAX_OPUS_FRAME_BYTES

SAMPLE_RATE_HZ = 16_000
CHANNELS = 1
FRAME_SAMPLES = 320  # 20 ms at 16 kHz
PCM16_FRAME_BYTES = FRAME_SAMPLES * 2  # 640 bytes
MAX_CONSECUTIVE_DECODE_ERRORS = 5


class OpusDecodeError(Exception):
    """Raised when an incoming binary WebSocket frame violates Opus packet constraints."""


class OpusDecoderProtocol(Protocol):
    """Protocol for decoding a single 20 ms Opus packet into 16 kHz mono PCM16 bytes."""

    def decode_frame(self, opus_packet: bytes) -> bytes: ...


def validate_opus_packet_bounds(opus_packet: bytes) -> None:
    """Reject empty or oversized (> 512 bytes) packets before touching native libopus."""
    if not opus_packet:
        raise OpusDecodeError("Empty Opus audio packet")
    if len(opus_packet) > MAX_OPUS_FRAME_BYTES:
        raise OpusDecodeError(
            f"Opus packet size {len(opus_packet)} exceeds max {MAX_OPUS_FRAME_BYTES} bytes"
        )


class LibOpusDecoder:
    """Production libopus decoder using opuslib (installed in CUDA worker container)."""

    def __init__(self) -> None:
        try:
            import opuslib  # type: ignore[import-not-found]
        except ImportError as exc:
            raise RuntimeError(
                "opuslib/libopus is required for LibOpusDecoder (use worker CUDA image)"
            ) from exc
        self._decoder = opuslib.Decoder(SAMPLE_RATE_HZ, CHANNELS)

    def decode_frame(self, opus_packet: bytes) -> bytes:
        validate_opus_packet_bounds(opus_packet)
        try:
            pcm: bytes = self._decoder.decode(opus_packet, FRAME_SAMPLES)
        except Exception as exc:
            raise OpusDecodeError(f"libopus decode failure: {exc}") from exc
        if len(pcm) != PCM16_FRAME_BYTES:
            raise OpusDecodeError(f"Unexpected decoded PCM length: {len(pcm)}")
        return pcm


class GuardedOpusStreamDecoder:
    """Wraps any OpusDecoderProtocol and tracks consecutive decode errors (threshold = 5)."""

    def __init__(self, inner: OpusDecoderProtocol) -> None:
        self._inner = inner
        self._consecutive_errors = 0

    @property
    def consecutive_errors(self) -> int:
        return self._consecutive_errors

    def decode(self, opus_packet: bytes) -> bytes:
        try:
            validate_opus_packet_bounds(opus_packet)
            pcm = self._inner.decode_frame(opus_packet)
        except OpusDecodeError:
            self._consecutive_errors += 1
            raise
        self._consecutive_errors = 0
        return pcm

    def is_fatal(self) -> bool:
        return self._consecutive_errors >= MAX_CONSECUTIVE_DECODE_ERRORS
