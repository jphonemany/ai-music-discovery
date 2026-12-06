"""Two-tier natural-language playlist prompt parsing (recommendation-design.md §5).

Tier 1 (preferred): Ollama produces structured JSON directly from the prompt,
validated against PlaylistPreferences; one retry on invalid JSON before
falling back.
Tier 2 (fallback, zero external-LLM dependency): a small curated keyword
lexicon for mood/energy, substring matching against a fixed genre/vocal
vocabulary, and - for anything the lexicon misses - nearest-match against a
handful of embedded mood descriptors. Markedly less nuanced than the Ollama
tier (the design doc says as much), but keeps prompt parsing functional with
Ollama down.
"""

import json
import logging

from pydantic import BaseModel, ValidationError, computed_field, field_validator

from app.embeddings import cosine_similarity, embed_text
from app.ollama_client import OllamaClient

logger = logging.getLogger(__name__)

_PROMPT_TEMPLATE = """Parse the listener's request below into a JSON object with exactly these fields:
- "mood": one of "energetic", "reflective", "melancholic", "happy", "romantic", "aggressive", "focused" (pick the closest)
- "energy": one of "low", "medium", "high"
- "genres": a list of music genre names mentioned or implied (lowercase, can be empty)
- "vocal_preference": one of "instrumental", "female vocals", "male vocals", "soft vocals", or null if not mentioned
- "novelty_level": a number from 0.0 (stick to familiar favorites) to 1.0 (discover something new)

Respond with ONLY the JSON object, no other text, no markdown code fences.

Listener's request: "{prompt}\""""

# Tier 2 lexicon: substring -> (mood, energy). Checked in order; first match wins.
_MOOD_LEXICON: list[tuple[str, str, str]] = [
    ("rainy", "reflective", "low"),
    ("calm", "reflective", "low"),
    ("chill", "reflective", "low"),
    ("relax", "reflective", "low"),
    ("mellow", "reflective", "low"),
    ("sad", "melancholic", "low"),
    ("cry", "melancholic", "low"),
    ("heartbreak", "melancholic", "low"),
    ("workout", "energetic", "high"),
    ("gym", "energetic", "high"),
    ("party", "energetic", "high"),
    ("hype", "energetic", "high"),
    ("pump up", "energetic", "high"),
    ("happy", "happy", "medium"),
    ("upbeat", "happy", "medium"),
    ("feel good", "happy", "medium"),
    ("romantic", "romantic", "medium"),
    ("love", "romantic", "medium"),
    ("angry", "aggressive", "high"),
    ("rage", "aggressive", "high"),
    ("focus", "focused", "medium"),
    ("study", "focused", "low"),
]

_MOOD_DESCRIPTORS: dict[str, str] = {
    "energetic": "high energy exciting upbeat pump up workout intense",
    "reflective": "calm relaxing peaceful mellow slow thoughtful",
    "melancholic": "sad emotional heartbroken somber sorrowful",
    "happy": "joyful cheerful fun feel good positive",
    "romantic": "love romance intimate tender affectionate",
    "aggressive": "angry intense hard heavy aggressive",
    "focused": "concentration studying background focus productive",
}

# Same energy label per mood as the lexicon above, used when the embedding
# fallback picks a mood the lexicon itself didn't directly match.
_MOOD_ENERGY: dict[str, str] = {
    "energetic": "high",
    "reflective": "low",
    "melancholic": "low",
    "happy": "medium",
    "romantic": "medium",
    "aggressive": "high",
    "focused": "medium",
}

_KNOWN_GENRES = [
    "k-pop", "kpop", "hip hop", "hip-hop", "rap", "pop", "rock", "jazz", "classical",
    "electronic", "edm", "indie", "metal", "country", "r&b", "rnb", "folk", "reggae",
    "punk", "soul", "blues", "funk", "disco", "house", "techno",
]

_VOCAL_KEYWORDS: list[tuple[str, str]] = [
    ("instrumental", "instrumental"),
    ("no vocals", "instrumental"),
    ("female vocal", "female vocals"),
    ("female singer", "female vocals"),
    ("male vocal", "male vocals"),
    ("male singer", "male vocals"),
    ("soft vocal", "soft vocals"),
    ("gentle vocal", "soft vocals"),
]

_DISCOVERY_KEYWORDS = ["discover", "new music", "something different", "never heard"]
_FAMILIAR_KEYWORDS = ["familiar", "favorites", "favourite", "stuff i know", "old"]


_ALLOWED_MOODS = frozenset(_MOOD_DESCRIPTORS)
_ALLOWED_ENERGY = frozenset({"low", "medium", "high"})
_ALLOWED_VOCALS = frozenset(label for _, label in _VOCAL_KEYWORDS)
_MAX_GENRES = 10
_MAX_GENRE_LENGTH = 40


class PlaylistPreferences(BaseModel):
    """Parsed playlist preferences.

    The Ollama tier fills this from LLM output, and the user's prompt is part of
    that LLM input, so the output is untrusted (prompt injection). The validators
    below keep every field inside the vocabulary the rest of the pipeline expects
    instead of trusting whatever the model returned.
    """

    mood: str | None = None
    energy: str | None = None
    genres: list[str] = []
    vocal_preference: str | None = None
    novelty_level: float = 0.5

    @field_validator("mood", mode="before")
    @classmethod
    def _known_mood(cls, value):
        return value if isinstance(value, str) and value in _ALLOWED_MOODS else None

    @field_validator("energy", mode="before")
    @classmethod
    def _known_energy(cls, value):
        return value if isinstance(value, str) and value in _ALLOWED_ENERGY else None

    @field_validator("vocal_preference", mode="before")
    @classmethod
    def _known_vocals(cls, value):
        return value if isinstance(value, str) and value in _ALLOWED_VOCALS else None

    @field_validator("genres", mode="before")
    @classmethod
    def _short_genre_list(cls, value):
        if not isinstance(value, list):
            return []
        cleaned = [g.strip().lower() for g in value if isinstance(g, str) and 0 < len(g.strip()) <= _MAX_GENRE_LENGTH]
        return cleaned[:_MAX_GENRES]

    @field_validator("novelty_level")
    @classmethod
    def _clamp_novelty(cls, value: float) -> float:
        return min(1.0, max(0.0, value))

    @computed_field
    @property
    def familiarity_level(self) -> float:
        """Derived, not independently parsed - the design doc's two axes
        (noveltyLevel/familiarityLevel) both drive the single discoveryWeight
        override, so they're modeled as complementary rather than parsed
        separately (see docs/roadmap.md Stage 8 notes for why)."""
        return 1.0 - self.novelty_level


async def parse_prompt(prompt: str, ollama_client: OllamaClient | None = None) -> PlaylistPreferences:
    client = ollama_client or OllamaClient()
    parsed = await _parse_with_ollama(prompt, client)
    if parsed is not None:
        return parsed
    return _parse_with_lexicon(prompt)


async def _parse_with_ollama(prompt: str, client: OllamaClient) -> PlaylistPreferences | None:
    for attempt in range(2):
        raw = await client.generate(_PROMPT_TEMPLATE.format(prompt=prompt))
        if raw is None:
            return None
        try:
            data = json.loads(_strip_code_fences(raw))
            return PlaylistPreferences(**data)
        except (json.JSONDecodeError, ValidationError) as e:
            logger.info("Ollama prompt-parse attempt %d produced invalid JSON, %s: %s",
                        attempt + 1, "retrying" if attempt == 0 else "falling back to lexicon", e)
    return None


def _strip_code_fences(text: str) -> str:
    text = text.strip()
    if text.startswith("```"):
        lines = text.split("\n")
        text = "\n".join(lines[1:-1]) if len(lines) > 2 else text.strip("`")
    return text.strip()


def _parse_with_lexicon(prompt: str) -> PlaylistPreferences:
    lower = prompt.lower()

    mood, energy = None, None
    for keyword, m, e in _MOOD_LEXICON:
        if keyword in lower:
            mood, energy = m, e
            break
    if mood is None:
        mood = _nearest_mood_by_embedding(prompt)
        energy = _MOOD_ENERGY[mood]

    genres = [g for g in _KNOWN_GENRES if g in lower]

    vocal_preference = None
    for keyword, label in _VOCAL_KEYWORDS:
        if keyword in lower:
            vocal_preference = label
            break

    novelty_level = 0.5
    if any(k in lower for k in _DISCOVERY_KEYWORDS):
        novelty_level = 0.8
    elif any(k in lower for k in _FAMILIAR_KEYWORDS):
        novelty_level = 0.2

    return PlaylistPreferences(
        mood=mood, energy=energy, genres=genres,
        vocal_preference=vocal_preference, novelty_level=novelty_level)


def _nearest_mood_by_embedding(prompt: str) -> str:
    prompt_vector = embed_text(prompt)
    best_mood, best_similarity = "happy", -1.0
    for mood, descriptor in _MOOD_DESCRIPTORS.items():
        similarity = cosine_similarity(prompt_vector, embed_text(descriptor))
        if similarity > best_similarity:
            best_mood, best_similarity = mood, similarity
    return best_mood
