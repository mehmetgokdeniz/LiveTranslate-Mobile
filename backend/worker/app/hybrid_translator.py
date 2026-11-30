"""Tier 2 Contextual Hybrid LLM Translator with 4-utterance window, glossary & 2.5s fallback."""

import asyncio
from collections.abc import Sequence
from dataclasses import dataclass

import httpx

from livetranslate_shared.protocol import GlossaryTermWire

MAX_CONTEXT_UTTERANCES = 4
CONNECT_TIMEOUT_SECONDS = 0.5


@dataclass(frozen=True, slots=True)
class ContextUtterance:
    """Finalized utterance stored in the sliding context window."""

    source_text: str
    translated_text: str


@dataclass(frozen=True, slots=True)
class PolishResult:
    """Output of Tier 2 contextual refinement (or instant Tier 1 NLLW fallback)."""

    translated_text: str
    polished_by_llm: bool


def build_polish_messages(
    *,
    source_text: str,
    draft_translation: str,
    target_lang: str,
    context_window: Sequence[ContextUtterance],
    glossary_terms: Sequence[GlossaryTermWire],
) -> list[dict[str, str]]:
    """Construct concise, deterministic chat messages for OpenAI-compatible LLM endpoints."""
    glossary_block = ""
    if glossary_terms:
        pairs = ", ".join(f"{t.source_term} => {t.target_term}" for t in glossary_terms[:50])
        glossary_block = f" Mandatory glossary mappings: [{pairs}]."

    history_lines = [
        f"- SRC: {u.source_text} | TR: {u.translated_text}"
        for u in context_window[-MAX_CONTEXT_UTTERANCES:]
    ]
    history_block = "\n".join(history_lines) if history_lines else "(none)"

    system_prompt = (
        f"You are a real-time video subtitle editor translating into '{target_lang}'. "
        "Refine the instant draft into natural, concise, idiomatic subtitles preserving speaker "
        "tone and slang. Return ONLY the final translated subtitle text with no quotes or notes."
        f"{glossary_block}"
    )
    user_prompt = (
        f"Recent finalized context:\n{history_block}\n\n"
        f"Current source: {source_text}\n"
        f"Instant draft: {draft_translation}\n"
        "Polished subtitle:"
    )
    return [
        {"role": "system", "content": system_prompt},
        {"role": "user", "content": user_prompt},
    ]


class HybridTranslator:
    """Async OpenAI-compatible Tier 2 LLM client with strict timeout & instant NLLW fallback."""

    def __init__(
        self,
        *,
        base_url: str,
        api_key: str,
        model: str,
        timeout_ms: int = 2500,
        http_client: httpx.AsyncClient | None = None,
    ) -> None:
        self._endpoint = f"{base_url.rstrip('/')}/chat/completions"
        self._api_key = api_key
        self._model = model
        self._timeout_seconds = max(0.05, timeout_ms / 1000.0)
        self._external_client = http_client
        self.fallback_count: int = 0

    async def polish(
        self,
        *,
        source_text: str,
        draft_translation: str,
        target_lang: str,
        context_window: Sequence[ContextUtterance],
        glossary_terms: Sequence[GlossaryTermWire],
    ) -> PolishResult:
        """Refine draft translation within hard timeout budget; fall back to draft on any error."""
        if not source_text.strip() or not draft_translation.strip():
            return PolishResult(translated_text=draft_translation, polished_by_llm=False)

        messages = build_polish_messages(
            source_text=source_text,
            draft_translation=draft_translation,
            target_lang=target_lang,
            context_window=context_window,
            glossary_terms=glossary_terms,
        )
        payload = {
            "model": self._model,
            "messages": messages,
            "temperature": 0.2,
            "max_tokens": 160,
        }
        headers = {"Authorization": f"Bearer {self._api_key}", "Content-Type": "application/json"}

        try:
            polished = await asyncio.wait_for(
                self._request_completion(payload=payload, headers=headers),
                timeout=self._timeout_seconds,
            )
        except (TimeoutError, httpx.HTTPError, ValueError, KeyError):
            self.fallback_count += 1
            return PolishResult(translated_text=draft_translation, polished_by_llm=False)

        if not polished:
            self.fallback_count += 1
            return PolishResult(translated_text=draft_translation, polished_by_llm=False)
        return PolishResult(translated_text=polished, polished_by_llm=True)

    async def _request_completion(
        self, *, payload: dict[str, object], headers: dict[str, str]
    ) -> str:
        timeout = httpx.Timeout(
            connect=min(CONNECT_TIMEOUT_SECONDS, self._timeout_seconds),
            read=self._timeout_seconds,
            write=self._timeout_seconds,
            pool=self._timeout_seconds,
        )
        if self._external_client is not None:
            resp = await self._external_client.post(
                self._endpoint, json=payload, headers=headers, timeout=timeout
            )
        else:
            async with httpx.AsyncClient(timeout=timeout) as client:
                resp = await client.post(self._endpoint, json=payload, headers=headers)

        if resp.status_code != 200:
            raise ValueError(f"LLM returned HTTP {resp.status_code}")
        data = resp.json()
        choices = data.get("choices")
        if not isinstance(choices, list) or not choices:
            raise ValueError("Missing LLM choices")
        first = choices[0]
        if not isinstance(first, dict):
            raise ValueError("Malformed choice payload")
        message = first.get("message")
        if not isinstance(message, dict):
            raise ValueError("Malformed message payload")
        content = message.get("content")
        return content.strip() if isinstance(content, str) else ""
