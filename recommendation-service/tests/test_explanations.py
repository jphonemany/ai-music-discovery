from app.explanations import ExplanationRequest, build_prompt, generate_explanation


class FakeOllamaClient:
    def __init__(self, response: str | None):
        self.response = response
        self.last_prompt: str | None = None

    async def generate(self, prompt: str) -> str | None:
        self.last_prompt = prompt
        return self.response


def make_request(**overrides) -> ExplanationRequest:
    defaults = dict(
        artist_name="Muse",
        matched_seed_artist="Radiohead",
        matched_tags=["alternative rock", "rock"],
        novelty_score=0.5,
    )
    defaults.update(overrides)
    return ExplanationRequest(**defaults)


def test_build_prompt_includes_all_evidence_fields():
    prompt = build_prompt(make_request())

    assert "Muse" in prompt
    assert "Radiohead" in prompt
    assert "alternative rock" in prompt
    assert "0.5" in prompt


def test_build_prompt_handles_no_matched_tags():
    prompt = build_prompt(make_request(matched_tags=[]))

    assert "none listed" in prompt


async def test_generate_explanation_returns_ollama_text():
    fake_client = FakeOllamaClient(response="Because you like Radiohead, Muse shares a similar rock sound.")

    result = await generate_explanation(make_request(), client=fake_client)

    assert result.explanation == "Because you like Radiohead, Muse shares a similar rock sound."
    assert "Muse" in fake_client.last_prompt
    assert "Radiohead" in fake_client.last_prompt


async def test_generate_explanation_returns_none_when_ollama_unavailable():
    fake_client = FakeOllamaClient(response=None)

    result = await generate_explanation(make_request(), client=fake_client)

    assert result.explanation is None
