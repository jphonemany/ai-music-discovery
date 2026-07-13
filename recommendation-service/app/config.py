from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env")

    service_name: str = "recommendation-service"
    port: int = 8000
    chroma_persist_dir: str = "./chroma-data"
    ollama_base_url: str = "http://localhost:11434"
    ollama_model: str = "qwen2.5:7b"
    lastfm_api_key: str = ""
    musicbrainz_user_agent: str = "ai-music-discovery/0.1 ( portfolio-project )"


settings = Settings()
