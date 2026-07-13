from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    service_name: str = "recommendation-service"
    port: int = 8000
    chroma_persist_dir: str = "./chroma-data"
    ollama_base_url: str = "http://localhost:11434"
    lastfm_api_key: str = ""
    musicbrainz_user_agent: str = "ai-music-discovery/0.1 ( portfolio-project )"

    class Config:
        env_file = ".env"


settings = Settings()
