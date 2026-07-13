import httpx
import pytest

from app.ollama_client import OllamaClient


@pytest.fixture
def client():
    return OllamaClient(base_url="http://localhost:11434", model="test-model")


async def test_generate_returns_response_text(httpx_mock, client):
    httpx_mock.add_response(json={"response": "A friendly explanation.", "done": True})

    result = await client.generate("some prompt")

    assert result == "A friendly explanation."


async def test_generate_sends_expected_payload(httpx_mock, client):
    httpx_mock.add_response(json={"response": "text", "done": True})

    await client.generate("write a sentence")

    request = httpx_mock.get_requests()[0]
    assert request.url == "http://localhost:11434/api/generate"
    import json
    body = json.loads(request.content)
    assert body == {"model": "test-model", "prompt": "write a sentence", "stream": False}


async def test_generate_returns_none_on_connection_error(httpx_mock, client):
    httpx_mock.add_exception(httpx.ConnectError("connection refused"))

    result = await client.generate("some prompt")

    assert result is None


async def test_generate_returns_none_on_http_error(httpx_mock, client):
    httpx_mock.add_response(status_code=500)

    result = await client.generate("some prompt")

    assert result is None


async def test_generate_returns_none_on_blank_response(httpx_mock, client):
    httpx_mock.add_response(json={"response": "   ", "done": True})

    result = await client.generate("some prompt")

    assert result is None
