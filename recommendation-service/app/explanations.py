"""Generates prose explanations from recommendation evidence (recommendation-design.md §4).

The prompt hands the model *only* the evidence already computed during
ranking (never lets it see the full candidate pool or invent alternatives),
and instructs it to reference nothing else. This module does not itself
validate the output against hallucination - see the backend's
ExplanationValidator, since the backend is what holds the user's full known-
artist list needed to actually check that ("the backend validates the output
post-hoc", per §4 point 3).
"""

from pydantic import BaseModel

from app.ollama_client import OllamaClient

_PROMPT_TEMPLATE = """You are writing a one-sentence explanation for why a listener might enjoy a music recommendation.

Facts you may use (do not mention any artist, genre, or fact not listed here):
- Recommended artist: {artist_name}
- Matched because the listener already listens to: {matched_seed_artist}
- Shared tags/genres: {matched_tags}
- Novelty score (0=very similar to what they know, 1=quite different): {novelty_score}

Write exactly one sentence, no more than 30 words, in a friendly but factual tone, entirely in English. Do not \
invent any other artist, genre, or fact. Do not use quotation marks or any non-English words."""


class ExplanationRequest(BaseModel):
    artist_name: str
    matched_seed_artist: str
    matched_tags: list[str]
    novelty_score: float


class ExplanationResponse(BaseModel):
    explanation: str | None


def build_prompt(request: ExplanationRequest) -> str:
    tags = ", ".join(request.matched_tags) if request.matched_tags else "none listed"
    return _PROMPT_TEMPLATE.format(
        artist_name=request.artist_name,
        matched_seed_artist=request.matched_seed_artist,
        matched_tags=tags,
        novelty_score=round(request.novelty_score, 2),
    )


async def generate_explanation(request: ExplanationRequest, client: OllamaClient | None = None) -> ExplanationResponse:
    client = client or OllamaClient()
    prompt = build_prompt(request)
    text = await client.generate(prompt)
    return ExplanationResponse(explanation=text)
