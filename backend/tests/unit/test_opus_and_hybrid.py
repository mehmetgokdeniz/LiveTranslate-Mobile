"""Unit tests for Opus decoder bounds and Tier 2 Hybrid LLM 2,500 ms timeout fallback."""

import asyncio
import json

import httpx
import pytest

from livetranslate_shared.protocol import GlossaryTermWire
from worker.app.hybrid_translator import (
    ContextUtterance,
    HybridTranslator,
    build_polish_messages,
)
from worker.app.opus_decoder import (
    PCM16_FRAME_BYTES,
    GuardedOpusStreamDecoder,
    OpusDecodeError,
)


class _FakeOpusDecoder:
    def decode_frame(self, opus_packet: bytes) -> bytes:
        if opus_packet == b"CORRUPT":
            raise OpusDecodeError("corrupt payload")
        return b"\x01\x00" * (PCM16_FRAME_BYTES // 2)


def test_opus_decoder_enforces_bounds_and_five_error_fatal_threshold() -> None:
    decoder = GuardedOpusStreamDecoder(_FakeOpusDecoder())
    assert len(decoder.decode(b"\xaa" * 40)) == PCM16_FRAME_BYTES

    with pytest.raises(OpusDecodeError):
        decoder.decode(b"")
    with pytest.raises(OpusDecodeError):
        decoder.decode(b"\xff" * 513)
    assert decoder.consecutive_errors == 2
    assert not decoder.is_fatal()

    # Valid frame resets consecutive error count
    decoder.decode(b"\xaa" * 20)
    assert decoder.consecutive_errors == 0

    for _ in range(5):
        with pytest.raises(OpusDecodeError):
            decoder.decode(b"CORRUPT")
    assert decoder.is_fatal()


def test_build_polish_messages_caps_context_to_4_and_includes_glossary() -> None:
    history = [ContextUtterance(f"s{i}", f"t{i}") for i in range(6)]
    glossary = [GlossaryTermWire(source_term="sharding", target_term="parçalama")]
    msgs = build_polish_messages(
        source_text="Let's discuss sharding.",
        draft_translation="Sharding tartışalım.",
        target_lang="tr",
        context_window=history,
        glossary_terms=glossary,
    )
    assert "sharding => parçalama" in msgs[0]["content"]
    assert "s0" not in msgs[1]["content"]
    assert "s1" not in msgs[1]["content"]
    assert "s2" in msgs[1]["content"]
    assert "s5" in msgs[1]["content"]


async def test_hybrid_translator_polishes_within_budget() -> None:
    def handler(request: httpx.Request) -> httpx.Response:
        body = json.loads(request.content.decode("utf-8"))
        assert body["model"] == "Qwen/Qwen2.5-7B-Instruct"
        assert "sharding => parçalama" in body["messages"][0]["content"]
        return httpx.Response(
            200,
            json={
                "choices": [
                    {"message": {"content": "Veritabanı parçalamayı yakından inceleyelim."}}
                ]
            },
        )

    async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
        translator = HybridTranslator(
            base_url="http://mock-llm/v1",
            api_key="EMPTY",
            model="Qwen/Qwen2.5-7B-Instruct",
            timeout_ms=1000,
            http_client=client,
        )
        res = await translator.polish(
            source_text="Let's look closely at database sharding.",
            draft_translation="Veritabanı sharding'e yakından bakalım.",
            target_lang="tr",
            context_window=[ContextUtterance("Welcome.", "Hoş geldiniz.")],
            glossary_terms=[GlossaryTermWire(source_term="sharding", target_term="parçalama")],
        )
    assert res.polished_by_llm is True
    assert res.translated_text == "Veritabanı parçalamayı yakından inceleyelim."
    assert translator.fallback_count == 0


async def test_hybrid_translator_falls_back_instantly_on_timeout_and_503() -> None:
    async def slow_handler(_request: httpx.Request) -> httpx.Response:
        await asyncio.sleep(0.5)
        return httpx.Response(200, json={"choices": [{"message": {"content": "too late"}}]})

    async with httpx.AsyncClient(transport=httpx.MockTransport(slow_handler)) as slow_client:
        translator = HybridTranslator(
            base_url="http://mock-llm/v1",
            api_key="EMPTY",
            model="Qwen/Qwen2.5-7B-Instruct",
            timeout_ms=80,
            http_client=slow_client,
        )
        res = await translator.polish(
            source_text="Hello world",
            draft_translation="Merhaba dünya",
            target_lang="tr",
            context_window=[],
            glossary_terms=[],
        )
    assert res.polished_by_llm is False
    assert res.translated_text == "Merhaba dünya"
    assert translator.fallback_count == 1

    def error_handler(_request: httpx.Request) -> httpx.Response:
        return httpx.Response(503, text="Service Unavailable")

    async with httpx.AsyncClient(transport=httpx.MockTransport(error_handler)) as err_client:
        translator_err = HybridTranslator(
            base_url="http://mock-llm/v1",
            api_key="EMPTY",
            model="Qwen/Qwen2.5-7B-Instruct",
            timeout_ms=500,
            http_client=err_client,
        )
        res_err = await translator_err.polish(
            source_text="Hello world",
            draft_translation="Merhaba dünya",
            target_lang="tr",
            context_window=[],
            glossary_terms=[],
        )
    assert res_err.polished_by_llm is False
    assert res_err.translated_text == "Merhaba dünya"
    assert translator_err.fallback_count == 1
