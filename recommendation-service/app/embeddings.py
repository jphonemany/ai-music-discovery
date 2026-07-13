"""Sentence-transformer embeddings for content similarity.

Text embedded is always "{artist name} {tags joined}" - a lightweight stand-in
for the fuller "name + genres + tags + description" spec from
docs/recommendation-design.md §1. The model is lazy-loaded (import + first use
of this module is the only place torch/sentence-transformers actually gets
loaded into memory) since not every recommendation-service request needs it.
"""

import numpy as np

_model = None


def _get_model():
    global _model
    if _model is None:
        from sentence_transformers import SentenceTransformer

        _model = SentenceTransformer("all-MiniLM-L6-v2")
    return _model


def embed_text(text: str) -> np.ndarray:
    model = _get_model()
    vector = model.encode(text, normalize_embeddings=True)
    return np.asarray(vector)


def embed_artist(name: str, tags: list[str]) -> np.ndarray:
    text = name if not tags else f"{name} {' '.join(tags)}"
    return embed_text(text)


def cosine_similarity(a: np.ndarray, b: np.ndarray) -> float:
    denom = np.linalg.norm(a) * np.linalg.norm(b)
    if denom == 0:
        return 0.0
    similarity = float(np.dot(a, b) / denom)
    # Embeddings are normalized so this should already be in [-1, 1]; clamp
    # defensively against floating-point drift and negative similarity (a
    # negative cosine isn't "anti-similar" in any useful sense for this scoring).
    return max(0.0, min(1.0, similarity))


def centroid(vectors: list[np.ndarray]) -> np.ndarray:
    if not vectors:
        raise ValueError("Cannot compute centroid of an empty vector list")
    return np.mean(np.stack(vectors), axis=0)
