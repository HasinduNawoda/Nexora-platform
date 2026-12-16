from __future__ import annotations

import hashlib
import os
import re
from typing import Protocol

import numpy as np

EMBEDDING_DIM = 384
DEFAULT_MODEL_NAME = os.getenv("NEXORA_EMBEDDING_MODEL", "BAAI/bge-small-en-v1.5")

_TOKEN_RE = re.compile(r"[a-z0-9+.#-]{2,}")


class EmbeddingBackend(Protocol):
    name: str
    model_name: str

    def embed(self, text: str) -> list[float]:
        ...


class HashingProjectionBackend:
    """
    Deterministic, zero-weight 384-dim L2-normalized embedding backend using
    signed feature hashing over word unigrams, bigrams, and character trigrams.
    Used in CI/unit tests where external model downloads are disabled.
    """

    name = "hashing"

    def __init__(self, model_name: str = "hashing-384-v1") -> None:
        self.model_name = model_name

    def embed(self, text: str) -> list[float]:
        vec = np.zeros(EMBEDDING_DIM, dtype=np.float32)
        cleaned = (text or "").lower().strip()
        if not cleaned:
            vec[0] = 1.0
            return vec.tolist()

        tokens = _TOKEN_RE.findall(cleaned)
        features: list[tuple[str, float]] = []
        for tok in tokens[:512]:
            features.append((f"w:{tok}", 1.0))
            if len(tok) >= 4:
                for i in range(len(tok) - 2):
                    features.append((f"c:{tok[i:i+3]}", 0.35))
        for i in range(len(tokens[:256]) - 1):
            features.append((f"b:{tokens[i]}_{tokens[i+1]}", 0.75))

        for feat, weight in features:
            digest = hashlib.blake2b(feat.encode("utf-8"), digest_size=8).digest()
            idx = int.from_bytes(digest[:4], "little") % EMBEDDING_DIM
            sign = 1.0 if (digest[4] & 1) == 0 else -1.0
            vec[idx] += sign * weight

        norm = float(np.linalg.norm(vec))
        if norm > 1e-12:
            vec /= norm
        else:
            vec[0] = 1.0
        return vec.tolist()


class FastEmbedBackend:
    """ONNX-quantized transformer embeddings via fastembed (no PyTorch runtime needed)."""

    name = "fastembed"

    def __init__(self, model_name: str = DEFAULT_MODEL_NAME) -> None:
        from fastembed import TextEmbedding

        self.model_name = model_name
        cache_dir = os.getenv("FASTEMBED_CACHE_PATH", "/app/.cache/fastembed")
        self._model = TextEmbedding(model_name=model_name, cache_dir=cache_dir)

    def embed(self, text: str) -> list[float]:
        normalized_input = (text or "").strip() or "technology news"
        vectors = list(self._model.embed([normalized_input[:8000]]))
        arr = np.asarray(vectors[0], dtype=np.float32)
        norm = float(np.linalg.norm(arr))
        if norm > 1e-12:
            arr /= norm
        return arr.tolist()


_cached_backend: EmbeddingBackend | None = None


def get_embedding_backend() -> EmbeddingBackend:
    global _cached_backend
    if _cached_backend is not None:
        return _cached_backend

    mode = os.getenv("NEXORA_EMBEDDING_BACKEND", "fastembed").strip().lower()
    if mode == "hashing":
        _cached_backend = HashingProjectionBackend()
        return _cached_backend

    try:
        _cached_backend = FastEmbedBackend()
    except Exception:
        # Graceful fallback if model download/cache is unavailable in restricted environments
        _cached_backend = HashingProjectionBackend(model_name="hashing-fallback-384")
    return _cached_backend
