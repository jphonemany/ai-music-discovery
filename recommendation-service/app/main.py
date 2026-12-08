import logging
import time
from contextlib import asynccontextmanager

from fastapi import FastAPI
from pydantic import BaseModel, Field

from app.config import settings
from app.embeddings import embed_text
from app.explanations import ExplanationRequest, ExplanationResponse, generate_explanation
from app.playlist_analysis import PlaylistAnalysisRequest, PlaylistAnalysisResponse, analyze_playlist
from app.prompt_parser import PlaylistPreferences, parse_prompt
from app.recommendations import RankRequest, RankResponse, generate_recommendations

logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(_: FastAPI):
    """Loads the sentence-transformers model at process startup instead of
    on a real user's first request.

    Found live in Stage 13's metrics-measurement exercise: embed_text's lazy
    singleton (see embeddings.py) meant the FIRST real call - here, a real
    user's first "Generate recommendations" click - paid the full model-load
    cost synchronously, observed as an ~89 second request with no configured
    timeout to fail it fast (also fixed, see backend's RestClientConfig).
    Paying that cost once at startup instead means it never lands on a user.
    """
    start = time.monotonic()
    embed_text("warm up")
    logger.info("Embedding model warm-up complete in %.2fs", time.monotonic() - start)
    yield


app = FastAPI(
    title="AI Music Discovery - Recommendation Service",
    description="Internal service: feature engineering, similarity, clustering, ranking, embeddings.",
    version="0.1.0",
    lifespan=lifespan,
)


class PromptParseRequest(BaseModel):
    prompt: str = Field(min_length=1, max_length=1000)


@app.get("/health")
def health() -> dict:
    return {"status": "UP", "service": settings.service_name}


@app.post("/recommendations/rank")
async def rank_recommendations(request: RankRequest) -> RankResponse:
    return await generate_recommendations(request)


@app.post("/explanations/generate")
async def generate_explanation_endpoint(request: ExplanationRequest) -> ExplanationResponse:
    return await generate_explanation(request)


@app.post("/prompt/parse")
async def parse_prompt_endpoint(request: PromptParseRequest) -> PlaylistPreferences:
    return await parse_prompt(request.prompt)


@app.post("/playlists/analyze")
async def analyze_playlist_endpoint(request: PlaylistAnalysisRequest) -> PlaylistAnalysisResponse:
    return await analyze_playlist(request)
