import json
import os
from datetime import datetime, timezone

os.environ["NEXORA_EMBEDDING_BACKEND"] = "hashing"

from fastapi.testclient import TestClient

from app.embeddings import EMBEDDING_DIM, get_embedding_backend
from app.features import extract_article_features
from app.main import app


client = TestClient(app)


def test_health_endpoint():
    resp = client.get("/health")
    assert resp.status_code == 200
    body = resp.json()
    assert body["status"] == "ok"
    assert body["embedding_dim"] == EMBEDDING_DIM


def test_feature_extraction_detects_deep_research_video_and_blocks():
    blocks = [
        {"id": "1", "type": "heading", "text": "Quantization & Attention Kernels"},
        {
            "id": "2",
            "type": "paragraph",
            "text": (
                "We benchmark INT4 transformer quantization, CUDA kernel latency, "
                "throughput, LoRA distillation, and perplexity across inference runs."
            ),
        },
        {"id": "3", "type": "video", "source": "youtube", "url": "https://www.youtube.com/embed/abc", "caption": "Walkthrough"},
    ]
    features = extract_article_features(
        title="Fast Transformer Inference",
        excerpt="Benchmarking quantized kernels",
        raw_content=json.dumps(blocks),
        read_time="9 min",
    )
    assert features.reading_depth == "DEEP_DIVE"
    assert features.technical_level == "DEEP_RESEARCH"
    assert features.media_format == "VIDEO_HEAVY"
    assert features.estimated_read_minutes == 9


def test_embed_and_recommend_prioritizes_matching_characteristics_and_diversity(monkeypatch):
    monkeypatch.setenv("ML_INTERNAL_TOKEN", "test-ml-internal-secret")
    backend = get_embedding_backend()
    ai_emb = backend.embed("Categories: AI. Transformer inference quantization benchmarks")
    sec_emb = backend.embed("Categories: Security. Zero-day CVE patch verification")
    hw_emb = backend.embed("Categories: Hardware. Consumer laptop battery roundup")

    now_iso = datetime.now(timezone.utc).date().isoformat()
    resp = client.post(
        "/internal/recommend",
        headers={"X-Internal-Token": "test-ml-internal-secret"},
        json={
            "user_profile": {
                "preferred_categories": ["AI", "Security"],
                "preferred_depth": "DEEP_DIVE",
                "preferred_tech_level": "DEEP_RESEARCH",
                "preferred_media_format": "TEXT_FOCUSED",
            },
            "interactions": [
                {
                    "article_id": 1,
                    "event_type": "READ_COMPLETE",
                    "embedding": ai_emb,
                    "created_at": datetime.now(timezone.utc).isoformat(),
                },
                {
                    "article_id": 2,
                    "event_type": "COMMENT",
                    "embedding": ai_emb,
                    "created_at": datetime.now(timezone.utc).isoformat(),
                },
            ],
            "candidates": [
                {
                    "article_id": 10,
                    "categories": ["AI"],
                    "reading_depth": "DEEP_DIVE",
                    "technical_level": "DEEP_RESEARCH",
                    "media_format": "TEXT_FOCUSED",
                    "date": now_iso,
                    "views": 120,
                    "embedding": ai_emb,
                },
                {
                    "article_id": 11,
                    "categories": ["Security"],
                    "reading_depth": "STANDARD",
                    "technical_level": "PRACTITIONER",
                    "media_format": "TEXT_FOCUSED",
                    "date": now_iso,
                    "views": 80,
                    "embedding": sec_emb,
                },
                {
                    "article_id": 12,
                    "categories": ["Hardware"],
                    "reading_depth": "QUICK_BRIEF",
                    "technical_level": "FOUNDATIONAL",
                    "media_format": "VIDEO_HEAVY",
                    "date": now_iso,
                    "views": 10,
                    "embedding": hw_emb,
                },
            ],
            "limit": 3,
        },
    )
    assert resp.status_code == 200
    data = resp.json()
    assert len(data["items"]) == 3
    assert data["items"][0]["article_id"] == 10
    assert data["items"][-1]["article_id"] == 12
    assert any("AI" in r for r in data["items"][0]["reasons"])
    assert data["user_vector"] is not None
    assert len(data["user_vector"]) == EMBEDDING_DIM


def test_internal_token_guard_when_configured(monkeypatch):
    monkeypatch.setenv("ML_INTERNAL_TOKEN", "super-secret-ml-token")
    unauth = client.post("/internal/embed-query", json={"text": "ai security"})
    assert unauth.status_code == 401

    auth = client.post(
        "/internal/embed-query",
        headers={"X-Internal-Token": "super-secret-ml-token"},
        json={"text": "ai security"},
    )
    assert auth.status_code == 200
    assert len(auth.json()["embedding"]) == EMBEDDING_DIM


def test_internal_token_guard_fails_closed_by_default_when_unset(monkeypatch):
    monkeypatch.delenv("ML_INTERNAL_TOKEN", raising=False)
    monkeypatch.delenv("NEXORA_REQUIRE_INTERNAL_TOKEN", raising=False)
    resp = client.post("/internal/embed-query", json={"text": "ai security"})
    assert resp.status_code == 503
