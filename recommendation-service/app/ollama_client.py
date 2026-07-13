"""Thin wrapper over Ollama's local /api/generate endpoint.

Same "never raise, degrade to None" contract as LastFmClient - explanation
prose is an optional enhancement (recommendation-design.md §4 point 4: "the
app never blocks on the LLM being available"), never a dependency for the
recommendation itself.
"""

import logging

import httpx

from app.config import settings

logger = logging.getLogger(__name__)

# Generous timeout: a cold-started local model can take several seconds just
# to load into memory before it generates anything, distinct from Ollama
# being unreachable entirely (which fails fast).
_TIMEOUT_SECONDS = 30.0


class OllamaClient:
    def __init__(self, base_url: str | None = None, model: str | None = None):
        self.base_url = base_url if base_url is not None else settings.ollama_base_url
        self.model = model if model is not None else settings.ollama_model

    async def generate(self, prompt: str) -> str | None:
        try:
            async with httpx.AsyncClient(timeout=_TIMEOUT_SECONDS) as client:
                response = await client.post(
                    f"{self.base_url}/api/generate",
                    json={"model": self.model, "prompt": prompt, "stream": False},
                )
            response.raise_for_status()
            body = response.json()
            text = body.get("response", "").strip()
            return text or None
        except httpx.HTTPError as e:
            logger.info("Ollama unavailable or request failed, falling back to template: %s", e)
            return None
