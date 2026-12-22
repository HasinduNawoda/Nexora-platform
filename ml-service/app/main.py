from __future__ import annotations

import hmac
import math
import os
from typing import Annotated, Any

from fastapi import Depends, FastAPI, Header, HTTPException, status
from pydantic import BaseModel, Field, StringConstraints, field_validator

from .embeddings import EMBEDDING_DIM, get_embedding_backend
from .features import extract_article_features
from .recommender import build_user_vector, load_model_weights, rank_candidates

app = FastAPI(title="Nexora ML Recommendation Service", version="1.0.0")


def verify_internal_token(x_internal_token: str | None = Header(default=None)) -> None:
    expected = os.getenv("ML_INTERNAL_TOKEN", "").strip()
    require_token = os.getenv("NEXORA_REQUIRE_INTERNAL_TOKEN", "true").strip().lower() == "true"
    if not expected:
        if require_token:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="Internal authentication token is required but not configured",
            )
        return
    if not x_internal_token or not hmac.compare_digest(x_internal_token, expected):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid internal service token",
        )


ShortStr = Annotated[str, StringConstraints(max_length=120)]


def _validate_finite_vector(value: list[float] | None) -> list[float] | None:
    if value is None:
        return None
    if len(value) > 1024:
        raise ValueError("Vector length exceeds maximum allowed dimension (1024)")
    for item in value:
        if not math.isfinite(item):
            raise ValueError("Vector elements must be finite numbers")
    return value


class EmbedArticleRequest(BaseModel):
    article_id: int
    title: str = Field(min_length=1, max_length=300)
    excerpt: str | None = Field(default=None, max_length=2000)
    content: str = Field(default="", max_length=60000)
    read_time: str | None = Field(default=None, max_length=50)
    categories: list[ShortStr] = Field(default_factory=list, max_length=30)


class EmbedArticleResponse(BaseModel):
    article_id: int
    embedding: list[float]
    word_count: int
    estimated_read_minutes: int
    reading_depth: str
    technical_level: str
    media_format: str
    model_name: str


class EmbedQueryRequest(BaseModel):
    text: str = Field(min_length=1, max_length=4000)


class EmbedQueryResponse(BaseModel):
    embedding: list[float]
    model_name: str


class InteractionSignal(BaseModel):
    article_id: int
    event_type: ShortStr
    embedding: list[float] | None = None
    created_at: ShortStr | None = None

    @field_validator("embedding")
    @classmethod
    def check_embedding(cls, v: list[float] | None) -> list[float] | None:
        return _validate_finite_vector(v)


class UserProfilePayload(BaseModel):
    preferred_categories: list[ShortStr] = Field(default_factory=list, max_length=50)
    preferred_depth: ShortStr = "ANY"
    preferred_tech_level: ShortStr = "ANY"
    preferred_media_format: ShortStr = "BALANCED"


class CandidateArticlePayload(BaseModel):
    article_id: int
    categories: list[ShortStr] = Field(default_factory=list, max_length=30)
    reading_depth: ShortStr = "STANDARD"
    technical_level: ShortStr = "PRACTITIONER"
    media_format: ShortStr = "BALANCED"
    date: ShortStr | None = None
    views: int = 0
    embedding: list[float] | None = None

    @field_validator("embedding")
    @classmethod
    def check_embedding(cls, v: list[float] | None) -> list[float] | None:
        return _validate_finite_vector(v)


class RecommendRequest(BaseModel):
    user_profile: UserProfilePayload
    interactions: list[InteractionSignal] = Field(default_factory=list, max_length=100)
    user_vector: list[float] | None = None
    candidates: list[CandidateArticlePayload] = Field(default_factory=list, max_length=200)
    limit: int = Field(default=12, ge=1, le=50)

    @field_validator("user_vector")
    @classmethod
    def check_user_vector(cls, v: list[float] | None) -> list[float] | None:
        return _validate_finite_vector(v)


class RankedArticleResponse(BaseModel):
    article_id: int
    score: float
    reasons: list[str]
    feature_breakdown: dict[str, float]


class RecommendResponse(BaseModel):
    items: list[RankedArticleResponse]
    user_vector: list[float] | None
    model_version: str


@app.get("/health")
def health() -> dict[str, Any]:
    backend = get_embedding_backend()
    _, version = load_model_weights()
    return {
        "status": "ok",
        "backend": backend.name,
        "model": backend.model_name,
        "ranker_version": version,
        "embedding_dim": EMBEDDING_DIM,
    }


@app.get("/internal/model-info", dependencies=[Depends(verify_internal_token)])
def model_info() -> dict[str, Any]:
    backend = get_embedding_backend()
    weights, version = load_model_weights()
    return {
        "embedding_backend": backend.name,
        "embedding_model": backend.model_name,
        "embedding_dim": EMBEDDING_DIM,
        "ranker_version": version,
        "weights": weights,
    }


@app.post(
    "/internal/embed-article",
    response_model=EmbedArticleResponse,
    dependencies=[Depends(verify_internal_token)],
)
def embed_article(req: EmbedArticleRequest) -> EmbedArticleResponse:
    backend = get_embedding_backend()
    features = extract_article_features(
        title=req.title,
        excerpt=req.excerpt,
        raw_content=req.content,
        read_time=req.read_time,
    )
    category_prefix = (
        "Categories: " + ", ".join(req.categories) + ". "
        if req.categories
        else ""
    )
    embedding = backend.embed(category_prefix + features.plain_text)

    return EmbedArticleResponse(
        article_id=req.article_id,
        embedding=embedding,
        word_count=features.word_count,
        estimated_read_minutes=features.estimated_read_minutes,
        reading_depth=features.reading_depth,
        technical_level=features.technical_level,
        media_format=features.media_format,
        model_name=backend.model_name,
    )


@app.post(
    "/internal/embed-query",
    response_model=EmbedQueryResponse,
    dependencies=[Depends(verify_internal_token)],
)
def embed_query(req: EmbedQueryRequest) -> EmbedQueryResponse:
    backend = get_embedding_backend()
    return EmbedQueryResponse(
        embedding=backend.embed(req.text),
        model_name=backend.model_name,
    )


@app.post(
    "/internal/recommend",
    response_model=RecommendResponse,
    dependencies=[Depends(verify_internal_token)],
)
def recommend(req: RecommendRequest) -> RecommendResponse:
    backend = get_embedding_backend()
    computed_vec = req.user_vector
    if computed_vec is None:
        computed_vec = build_user_vector(
            preferred_categories=req.user_profile.preferred_categories,
            interactions=[s.model_dump() for s in req.interactions],
            backend=backend,
        )

    profile_dict = req.user_profile.model_dump()
    profile_dict["has_behavior"] = any(s.embedding for s in req.interactions)

    ranked, version = rank_candidates(
        user_profile=profile_dict,
        candidates=[c.model_dump() for c in req.candidates],
        user_vector=computed_vec,
        limit=req.limit,
    )

    return RecommendResponse(
        items=[
            RankedArticleResponse(
                article_id=r.article_id,
                score=r.score,
                reasons=r.reasons,
                feature_breakdown=r.feature_breakdown,
            )
            for r in ranked
        ],
        user_vector=computed_vec,
        model_version=version,
    )
