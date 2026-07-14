from fastapi import FastAPI
from pydantic import BaseModel

from app.config import settings
from app.explanations import ExplanationRequest, ExplanationResponse, generate_explanation
from app.playlist_analysis import PlaylistAnalysisRequest, PlaylistAnalysisResponse, analyze_playlist
from app.prompt_parser import PlaylistPreferences, parse_prompt
from app.recommendations import RankRequest, RankResponse, generate_recommendations

app = FastAPI(
    title="AI Music Discovery - Recommendation Service",
    description="Internal service: feature engineering, similarity, clustering, ranking, embeddings.",
    version="0.1.0",
)


class PromptParseRequest(BaseModel):
    prompt: str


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
