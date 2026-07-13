import numpy as np
import pytest

from app.embeddings import centroid, cosine_similarity


def test_cosine_similarity_identical_vectors_is_one():
    v = np.array([1.0, 2.0, 3.0])
    assert cosine_similarity(v, v) == pytest.approx(1.0)


def test_cosine_similarity_orthogonal_vectors_is_zero():
    a = np.array([1.0, 0.0])
    b = np.array([0.0, 1.0])
    assert cosine_similarity(a, b) == pytest.approx(0.0)


def test_cosine_similarity_opposite_vectors_is_clamped_to_zero():
    a = np.array([1.0, 0.0])
    b = np.array([-1.0, 0.0])
    # Raw cosine would be -1; clamped since negative similarity isn't
    # meaningfully "anti-similar" for this scoring use case.
    assert cosine_similarity(a, b) == 0.0


def test_cosine_similarity_zero_vector_is_zero_not_a_div_by_zero_error():
    a = np.array([0.0, 0.0])
    b = np.array([1.0, 1.0])
    assert cosine_similarity(a, b) == 0.0


def test_centroid_averages_vectors():
    vectors = [np.array([1.0, 1.0]), np.array([3.0, 3.0])]
    result = centroid(vectors)
    assert result[0] == pytest.approx(2.0)
    assert result[1] == pytest.approx(2.0)


def test_centroid_empty_raises():
    with pytest.raises(ValueError):
        centroid([])
