"""
Offline training and evaluation pipeline for Nexora's Stage-2 ML re-ranker.

Trains a scikit-learn LogisticRegression model over the 7 recommender features
(semantic similarity, category overlap, reading depth match, technical level match,
media format match, recency decay, and popularity), evaluates offline ranking metrics
(Precision@K, Recall@K, NDCG@K, Catalog Coverage, Intra-List Diversity) against
Popularity and Pure-Semantic baselines, and exports calibrated weights to
app/artifacts/ranker_weights.json.
"""
from __future__ import annotations

import argparse
import json
import math
import os
import random
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import log_loss, roc_auc_score
from sklearn.model_selection import train_test_split
from sklearn.preprocessing import StandardScaler

from .embeddings import get_embedding_backend
from .evaluation import format_report, summarize_evaluation
from .recommender import (
    DEFAULT_WEIGHTS,
    DEPTH_ORDER,
    TECH_ORDER,
    _media_match,
    _ordered_match,
    build_user_vector,
    rank_candidates,
)

ARTIFACTS_DIR = Path(__file__).resolve().parent / "artifacts"
DEFAULT_OUTPUT_PATH = ARTIFACTS_DIR / "ranker_weights.json"

FEATURE_NAMES = [
    "semantic",
    "category",
    "depth",
    "tech_level",
    "media",
    "recency",
    "popularity",
]

_TOPIC_CORPUS: dict[str, list[str]] = {
    "AI": [
        "Transformer attention quantization and CUDA kernel optimization",
        "Multimodal reasoning agents and tool-use benchmarks",
        "Distilling small language models for edge inference",
        "Evaluating RAG faithfulness with hybrid retrieval",
    ],
    "Security": [
        "Zero-day TLS memory safety flaw patched across enterprise proxies",
        "Supply-chain signing and SLSA provenance verification",
        "Defending LLM APIs against indirect prompt injection",
        "Hardware security keys and passkey phishing resistance",
    ],
    "Dev": [
        "Spring Boot 3 virtual threads and PostgreSQL connection pooling",
        "Type-safe React 19 patterns and Vite bundle splitting",
        "Zero-downtime database migrations with pgvector indexes",
        "Building deterministic CI pipelines with multi-stage Docker",
    ],
    "Hardware": [
        "Next-gen NPU silicon efficiency for on-device ML",
        "RISC-V server core benchmarks and memory bandwidth",
        "High-density HBM4 memory stacking for training clusters",
        "Thermal limits in compact AI workstation GPUs",
    ],
    "Emerging": [
        "Photonic interconnects reducing datacenter energy draw",
        "Error-corrected logical qubits pass coherence milestone",
        "Neuromorphic event cameras for ultra-low-power robotics",
        "Autonomous lab synthesis accelerating battery electrolytes",
    ],
}


def generate_synthetic_benchmark(seed: int = 42, num_users: int = 40) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    rng = random.Random(seed)
    backend = get_embedding_backend()
    now = datetime.now(timezone.utc)

    articles: list[dict[str, Any]] = []
    aid = 1
    depths = ["QUICK_BRIEF", "STANDARD", "DEEP_DIVE"]
    techs = ["FOUNDATIONAL", "PRACTITIONER", "DEEP_RESEARCH"]
    medias = ["TEXT_FOCUSED", "VIDEO_HEAVY", "AUDIO_FRIENDLY", "BALANCED"]

    for cat, titles in _TOPIC_CORPUS.items():
        for idx, title in enumerate(titles):
            for variant in range(3):
                full_text = f"Categories: {cat}. {title} (edition {variant + 1})"
                emb = backend.embed(full_text)
                articles.append({
                    "article_id": aid,
                    "title": f"{title} #{variant + 1}",
                    "categories": [cat],
                    "reading_depth": depths[(idx + variant) % len(depths)],
                    "technical_level": techs[(idx + variant) % len(techs)],
                    "media_format": medias[(idx + variant) % len(medias)],
                    "date": (now - timedelta(days=rng.randint(0, 28))).date().isoformat(),
                    "views": rng.randint(25, 1800),
                    "embedding": emb,
                })
                aid += 1

    categories = list(_TOPIC_CORPUS.keys())
    sessions: list[dict[str, Any]] = []
    for uid in range(1, num_users + 1):
        pref_cats = rng.sample(categories, k=rng.choice([1, 2]))
        pref_depth = rng.choice(["ANY", "QUICK_BRIEF", "STANDARD", "DEEP_DIVE"])
        pref_tech = rng.choice(["ANY", "FOUNDATIONAL", "PRACTITIONER", "DEEP_RESEARCH"])
        pref_media = rng.choice(["BALANCED", "TEXT_FOCUSED", "VIDEO_HEAVY"])

        # Simulate 3 historical read/bookmark interactions aligned with user's latent profile
        in_topic = [a for a in articles if any(c in pref_cats for c in a["categories"])]
        hist_articles = rng.sample(in_topic, k=min(3, len(in_topic)))
        hist_ids = {a["article_id"] for a in hist_articles}

        interactions = [
            {
                "article_id": a["article_id"],
                "event_type": "READ_COMPLETE" if i == 0 else "BOOKMARK",
                "embedding": a["embedding"],
                "created_at": (now - timedelta(days=i + 1)).isoformat(),
            }
            for i, a in enumerate(hist_articles)
        ]

        candidates = [a for a in articles if a["article_id"] not in hist_ids]
        user_vec = build_user_vector(pref_cats, interactions, backend, now=now)

        # Ground-truth relevance scores driven by true user affinities + slight noise
        relevance_map: dict[int, float] = {}
        u_arr = np.asarray(user_vec, dtype=np.float32) if user_vec else None
        for cand in candidates:
            cat_hit = 1.0 if any(c in pref_cats for c in cand["categories"]) else 0.0
            d_match = _ordered_match(pref_depth, cand["reading_depth"], DEPTH_ORDER, 0.2)
            t_match = _ordered_match(pref_tech, cand["technical_level"], TECH_ORDER, 0.25)
            m_match = _media_match(pref_media, cand["media_format"])
            c_arr = np.asarray(cand["embedding"], dtype=np.float32)
            sem = ((float(np.dot(u_arr, c_arr)) + 1.0) / 2.0) if u_arr is not None else 0.5

            latent = 0.42 * sem + 0.30 * cat_hit + 0.14 * d_match + 0.10 * t_match + 0.04 * m_match
            prob = 1.0 / (1.0 + math.exp(-7.5 * (latent - 0.58)))
            if rng.random() < prob:
                relevance_map[cand["article_id"]] = 3.0 if (cat_hit > 0 and d_match >= 0.9) else 1.5
            else:
                relevance_map[cand["article_id"]] = 0.0

        sessions.append({
            "user_id": uid,
            "user_profile": {
                "preferred_categories": pref_cats,
                "preferred_depth": pref_depth,
                "preferred_tech_level": pref_tech,
                "preferred_media_format": pref_media,
                "has_behavior": True,
            },
            "user_vector": user_vec,
            "candidates": candidates,
            "relevance_map": relevance_map,
        })

    return articles, sessions


def _extract_feature_matrix(
    sessions: list[dict[str, Any]],
    now: datetime,
) -> tuple[np.ndarray, np.ndarray]:
    rows: list[list[float]] = []
    labels: list[int] = []

    for sess in sessions:
        prof = sess["user_profile"]
        pref_cats = {c.lower() for c in prof["preferred_categories"]}
        u_vec = np.asarray(sess["user_vector"], dtype=np.float32) if sess["user_vector"] else None

        for cand in sess["candidates"]:
            c_vec = np.asarray(cand["embedding"], dtype=np.float32)
            sem = ((float(np.dot(u_vec, c_vec)) + 1.0) / 2.0) if u_vec is not None else 0.5
            art_cats = [c.lower() for c in cand["categories"]]
            cat_overlap = (
                sum(1 for c in art_cats if c in pref_cats) / max(1, min(len(pref_cats), max(1, len(art_cats))))
                if pref_cats else 0.5
            )
            d_match = _ordered_match(prof["preferred_depth"], cand["reading_depth"], DEPTH_ORDER, 0.2)
            t_match = _ordered_match(prof["preferred_tech_level"], cand["technical_level"], TECH_ORDER, 0.25)
            m_match = _media_match(prof["preferred_media_format"], cand["media_format"])
            age_days = max(0.0, (now - datetime.fromisoformat(cand["date"]).replace(tzinfo=timezone.utc)).total_seconds() / 86400.0)
            recency = math.exp(-age_days / 14.0)
            popularity = min(1.0, math.log1p(cand["views"]) / math.log1p(1000))

            rows.append([sem, min(1.0, cat_overlap), d_match, t_match, m_match, recency, popularity])
            labels.append(1 if sess["relevance_map"].get(cand["article_id"], 0.0) > 0 else 0)

    return np.asarray(rows, dtype=np.float64), np.asarray(labels, dtype=np.int32)


def train_and_evaluate(output_path: Path = DEFAULT_OUTPUT_PATH, k: int = 5) -> dict[str, Any]:
    now = datetime.now(timezone.utc)
    articles, sessions = generate_synthetic_benchmark(seed=42, num_users=40)
    embeddings_by_id = {a["article_id"]: a["embedding"] for a in articles}

    X, y = _extract_feature_matrix(sessions, now=now)
    X_train, X_val, y_train, y_val = train_test_split(X, y, test_size=0.25, random_state=42, stratify=y)

    scaler = StandardScaler()
    X_train_scaled = scaler.fit_transform(X_train)
    X_val_scaled = scaler.transform(X_val)

    clf = LogisticRegression(C=1.0, max_iter=500, random_state=42)
    clf.fit(X_train_scaled, y_train)

    val_probs = clf.predict_proba(X_val_scaled)[:, 1]
    val_auc = float(roc_auc_score(y_val, val_probs))
    val_logloss = float(log_loss(y_val, val_probs))

    # Convert learned standardized coefficients into positive normalized ranking weights
    raw_coefs = np.maximum(0.02, clf.coef_[0])
    norm_coefs = raw_coefs / np.sum(raw_coefs)
    learned_weights = {name: round(float(w), 4) for name, w in zip(FEATURE_NAMES, norm_coefs)}

    # Evaluate Pop baseline, Pure Semantic baseline, and Hybrid+MMR ranker across sessions
    pop_recs: list[list[int]] = []
    sem_recs: list[list[int]] = []
    hybrid_recs: list[list[int]] = []
    relevances: list[dict[int, float]] = []

    for sess in sessions:
        cands = sess["candidates"]
        pop_sorted = sorted(cands, key=lambda c: c["views"], reverse=True)
        pop_recs.append([c["article_id"] for c in pop_sorted[:k]])

        u_vec = np.asarray(sess["user_vector"], dtype=np.float32)
        sem_sorted = sorted(
            cands,
            key=lambda c: float(np.dot(u_vec, np.asarray(c["embedding"], dtype=np.float32))),
            reverse=True,
        )
        sem_recs.append([c["article_id"] for c in sem_sorted[:k]])

        ranked, _ = rank_candidates(
            user_profile=sess["user_profile"],
            candidates=cands,
            user_vector=sess["user_vector"],
            limit=k,
            now=now,
        )
        hybrid_recs.append([r.article_id for r in ranked])
        relevances.append(sess["relevance_map"])

    pop_report = format_report("popularity_baseline", summarize_evaluation(pop_recs, relevances, embeddings_by_id, len(articles), k=k))
    sem_report = format_report("semantic_cosine_baseline", summarize_evaluation(sem_recs, relevances, embeddings_by_id, len(articles), k=k))
    hyb_report = format_report("hybrid_mmr_ranker", summarize_evaluation(hybrid_recs, relevances, embeddings_by_id, len(articles), k=k))

    output_path.parent.mkdir(parents=True, exist_ok=True)
    artifact = {
        "version": "logreg-hybrid-mmr-v1",
        "trained_at": now.isoformat(),
        "weights": learned_weights,
        "default_weights": DEFAULT_WEIGHTS,
        "validation_metrics": {
            "roc_auc": round(val_auc, 4),
            "log_loss": round(val_logloss, 4),
            "train_samples": int(len(y_train)),
            "val_samples": int(len(y_val)),
        },
        "offline_benchmark": [pop_report, sem_report, hyb_report],
    }
    with open(output_path, "w", encoding="utf-8") as fh:
        json.dump(artifact, fh, indent=2)

    return artifact


def main() -> None:
    parser = argparse.ArgumentParser(description="Train and evaluate Nexora Stage-2 ML ranker")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT_PATH)
    parser.add_argument("--k", type=int, default=5)
    args = parser.parse_args()

    os.environ.setdefault("NEXORA_EMBEDDING_BACKEND", "hashing")
    report = train_and_evaluate(output_path=args.output, k=args.k)
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
