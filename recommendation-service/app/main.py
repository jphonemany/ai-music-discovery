from fastapi import FastAPI

from app.config import settings
from app.recommendations import RankRequest, RankResponse, generate_recommendations

app = FastAPI(
    title="AI Music Discovery - Recommendation Service",
    description="Internal service: feature engineering, similarity, clustering, ranking, embeddings.",
    version="0.1.0",
)


@app.get("/health")
def health() -> dict:
    return {"status": "UP", "service": settings.service_name}


@app.post("/recommendations/rank")
async def rank_recommendations(request: RankRequest) -> RankResponse:
    return await generate_recommendations(request)
