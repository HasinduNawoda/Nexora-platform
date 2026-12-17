from __future__ import annotations

import json
import math
import os
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import numpy as np

from .embeddings import EMBEDDING_DIM, EmbeddingBackend

EVENT_WEIGHTS: dict[str, float] = {
    "READ_COMPLETE": 3.0,
    "COMMENT": 3.0,
    "BOOKMARK": 2.5,
    "ASK_EMA": 2.5,
    "LIKE": 2.0,
    "CLICK": 1.0,
    "DISMISS": -2.0,
}

DEFAULT_WEIGHTS: dict[str, float] = {
    "semantic": 0.34,
    "category": 0.24,
    "depth": 0.12,
    "tech_level": 0.12,
    "media": 0.06,
    "recency": 0.08,
    "popularity": 0.04,
}

DEPTH_ORDER = {"QUICK_BRIEF": 0, "STANDARD": 1, "DEEP_DIVE": 2}
TECH_ORDER = {"FOUNDATIONAL": 0, "PRACTITIONER": 1, "DEEP_RESEARCH": 2}


@dataclass(frozen=True)
class RankedItem:
    article_id: int
    score: float
    reasons: list[str]
    feature_breakdown: dict[str, float]


def load_model_weights() -> tuple[dict[str, float], str]:
    default_artifact = str(Path(__file__).resolve().parent / "artifacts" / "ranker_weights.json")
    path = os.getenv("NEXORA_RANKER_WEIGHTS_PATH", default_artifact).strip()
    if path and os.path.isfile(path):
        try:
            with open(path, "r", encoding="utf-8") as fh:
                payload = json.load(fh)
            weights = payload.get("weights", {})
            if isinstance(weights, dict) and all(k in weights for k in DEFAULT_WEIGHTS):
                return {k: float(weights[k]) for k in DEFAULT_WEIGHTS}, str(
                    payload.get("version", "trained-linear-v1")
                )
        except Exception:
            pass
    return dict(DEFAULT_WEIGHTS), "hybrid-mmr-v1"


def _parse_age_days(iso_str: str | None, now: datetime) -> float:
    if not iso_str:
        return 7.0
    try:
        cleaned = iso_str.strip()
        if len(cleaned) == 10:  # YYYY-MM-DD
            dt = datetime.fromisoformat(cleaned).replace(tzinfo=timezone.utc)
        else:
            dt = datetime.fromisoformat(cleaned.replace("Z", "+00:00"))
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=timezone.utc)
        delta_days = (now - dt).total_seconds() / 86400.0
        return max(0.0, delta_days)
    except Exception:
        return 7.0


def build_user_vector(
    preferred_categories: list[str],
    interactions: list[dict[str, Any]],
    backend: EmbeddingBackend,
    now: datetime | None = None,
) -> list[float] | None:
    now = now or datetime.now(timezone.utc)

    explicit_vec: np.ndarray | None = None
    cleaned_cats = [c.strip() for c in preferred_categories if c and c.strip()]
    if cleaned_cats:
        topic_text = "Technology and AI topics: " + ", ".join(cleaned_cats)
        explicit_vec = np.asarray(backend.embed(topic_text), dtype=np.float32)

    behavior_vec = np.zeros(EMBEDDING_DIM, dtype=np.float32)
    has_behavior = False

    for item in interactions:
        event_type = str(item.get("event_type", "")).upper()
        base_weight = EVENT_WEIGHTS.get(event_type)
        emb = item.get("embedding")
        if base_weight is None or not emb or len(emb) != EMBEDDING_DIM:
            continue

        age_days = _parse_age_days(item.get("created_at"), now)
        decay = math.exp(-math.log(2.0) * age_days / 14.0)
        behavior_vec += (base_weight * decay) * np.asarray(emb, dtype=np.float32)
        has_behavior = True

    behavior_norm = float(np.linalg.norm(behavior_vec)) if has_behavior else 0.0
    if has_behavior and behavior_norm > 1e-8:
        behavior_vec /= behavior_norm
    else:
        has_behavior = False

    if explicit_vec is not None and has_behavior:
        combined = 0.35 * explicit_vec + 0.65 * behavior_vec
    elif has_behavior:
        combined = behavior_vec
    elif explicit_vec is not None:
        combined = explicit_vec
    else:
        return None

    norm = float(np.linalg.norm(combined))
    if norm <= 1e-8:
        return None
    return (combined / norm).tolist()


def _ordered_match(preferred: str, actual: str, order_map: dict[str, int], mismatch_score: float) -> float:
    if not preferred or preferred == "ANY":
        return 0.75
    if preferred == actual:
        return 1.0
    p_idx = order_map.get(preferred)
    a_idx = order_map.get(actual)
    if p_idx is not None and a_idx is not None and abs(p_idx - a_idx) == 1:
        return 0.55
    return mismatch_score


def _media_match(preferred: str, actual: str) -> float:
    if not preferred or preferred == "BALANCED":
        return 0.8
    if preferred == actual:
        return 1.0
    return 0.35


def _build_reasons(
    matched_cats: list[str],
    sem_sim: float,
    depth_score: float,
    preferred_depth: str,
    tech_score: float,
    preferred_tech: str,
    media_score: float,
    preferred_media: str,
    recency: float,
    has_behavior: bool,
) -> list[str]:
    reasons: list[str] = []
    if matched_cats:
        reasons.append(f"Matches your interest in {', '.join(matched_cats[:2])}")
    if has_behavior and sem_sim >= 0.62:
        reasons.append("Similar to stories you engaged with")
    if preferred_depth != "ANY" and depth_score >= 0.99:
        reasons.append(f"Fits your {preferred_depth.replace('_', ' ').lower()} depth")
    if preferred_tech != "ANY" and tech_score >= 0.99:
        reasons.append(f"Tailored for {preferred_tech.replace('_', ' ').lower()} level")
    if preferred_media != "BALANCED" and media_score >= 0.99:
        reasons.append(f"Matches your {preferred_media.replace('_', ' ').lower()} format")
    if not reasons and recency >= 0.8:
        reasons.append("Fresh story in Nexora")
    if not reasons:
        reasons.append("Recommended for your profile")
    return reasons[:3]


def rank_candidates(
    user_profile: dict[str, Any],
    candidates: list[dict[str, Any]],
    user_vector: list[float] | None,
    limit: int = 12,
    mmr_lambda: float = 0.78,
    now: datetime | None = None,
) -> tuple[list[RankedItem], str]:
    now = now or datetime.now(timezone.utc)
    if not candidates:
        _, version = load_model_weights()
        return [], version

    weights, version = load_model_weights()
    pref_cats = {c.strip().lower(): c.strip() for c in user_profile.get("preferred_categories", []) if c}
    pref_depth = str(user_profile.get("preferred_depth", "ANY")).upper()
    pref_tech = str(user_profile.get("preferred_tech_level", "ANY")).upper()
    pref_media = str(user_profile.get("preferred_media_format", "BALANCED")).upper()
    has_behavior = bool(user_profile.get("has_behavior", False))

    u_vec = (
        np.asarray(user_vector, dtype=np.float32)
        if user_vector and len(user_vector) == EMBEDDING_DIM
        else None
    )

    scored: list[dict[str, Any]] = []
    for cand in candidates:
        art_cats = [str(c).strip() for c in cand.get("categories", []) if c]
        matched_cats = [pref_cats[c.lower()] for c in art_cats if c.lower() in pref_cats]

        emb = cand.get("embedding")
        cand_vec: np.ndarray | None = None
        if emb and len(emb) == EMBEDDING_DIM:
            arr = np.asarray(emb, dtype=np.float32)
            n = float(np.linalg.norm(arr))
            if n > 1e-8:
                cand_vec = arr / n

        if u_vec is not None and cand_vec is not None:
            raw_cos = float(np.dot(u_vec, cand_vec))
            sem_sim = max(0.0, min(1.0, (raw_cos + 1.0) / 2.0))
        else:
            sem_sim = 0.5

        if pref_cats:
            cat_overlap = len(matched_cats) / max(1, min(len(pref_cats), max(1, len(art_cats))))
            cat_overlap = min(1.0, cat_overlap)
        else:
            cat_overlap = 0.5

        depth_score = _ordered_match(
            pref_depth, str(cand.get("reading_depth", "STANDARD")).upper(), DEPTH_ORDER, 0.2
        )
        tech_score = _ordered_match(
            pref_tech, str(cand.get("technical_level", "PRACTITIONER")).upper(), TECH_ORDER, 0.25
        )
        media_score = _media_match(
            pref_media, str(cand.get("media_format", "BALANCED")).upper()
        )

        age_days = _parse_age_days(cand.get("date"), now)
        recency = math.exp(-age_days / 14.0)
        views = max(0, int(cand.get("views") or 0))
        popularity = min(1.0, math.log1p(views) / math.log1p(1000))

        base_score = (
            weights["semantic"] * sem_sim
            + weights["category"] * cat_overlap
            + weights["depth"] * depth_score
            + weights["tech_level"] * tech_score
            + weights["media"] * media_score
            + weights["recency"] * recency
            + weights["popularity"] * popularity
        )

        reasons = _build_reasons(
            matched_cats=matched_cats,
            sem_sim=sem_sim,
            depth_score=depth_score,
            preferred_depth=pref_depth,
            tech_score=tech_score,
            preferred_tech=pref_tech,
            media_score=media_score,
            preferred_media=pref_media,
            recency=recency,
            has_behavior=has_behavior,
        )

        scored.append({
            "article_id": int(cand["article_id"]),
            "score": round(float(base_score), 6),
            "vec": cand_vec,
            "reasons": reasons,
            "breakdown": {
                "semantic": round(sem_sim, 4),
                "category": round(cat_overlap, 4),
                "depth": round(depth_score, 4),
                "tech_level": round(tech_score, 4),
                "media": round(media_score, 4),
                "recency": round(recency, 4),
                "popularity": round(popularity, 4),
            },
        })

    # Greedy Maximal Marginal Relevance (MMR) re-ranking for diversity
    selected: list[dict[str, Any]] = []
    remaining = sorted(scored, key=lambda x: x["score"], reverse=True)
    target_k = max(1, min(limit, len(remaining)))

    while remaining and len(selected) < target_k:
        best_idx = 0
        best_mmr = -1e9
        for idx, item in enumerate(remaining):
            if not selected or item["vec"] is None:
                mmr_val = item["score"]
            else:
                max_sim = max(
                    float(np.dot(item["vec"], sel["vec"])) if sel["vec"] is not None else 0.0
                    for sel in selected
                )
                mmr_val = mmr_lambda * item["score"] - (1.0 - mmr_lambda) * max_sim
            if mmr_val > best_mmr:
                best_mmr = mmr_val
                best_idx = idx
        selected.append(remaining.pop(best_idx))

    ranked = [
        RankedItem(
            article_id=item["article_id"],
            score=item["score"],
            reasons=item["reasons"],
            feature_breakdown=item["breakdown"],
        )
        for item in selected
    ]
    return ranked, version
