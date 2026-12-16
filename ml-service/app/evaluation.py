from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Any

import numpy as np


def precision_at_k(recommended_ids: list[int], relevant_ids: set[int], k: int) -> float:
    if k <= 0 or not recommended_ids:
        return 0.0
    top_k = recommended_ids[:k]
    hits = sum(1 for item_id in top_k if item_id in relevant_ids)
    return hits / float(k)


def recall_at_k(recommended_ids: list[int], relevant_ids: set[int], k: int) -> float:
    if k <= 0 or not relevant_ids:
        return 0.0
    top_k = recommended_ids[:k]
    hits = sum(1 for item_id in top_k if item_id in relevant_ids)
    return hits / float(len(relevant_ids))


def ndcg_at_k(recommended_ids: list[int], relevance_map: dict[int, float], k: int) -> float:
    if k <= 0 or not recommended_ids or not relevance_map:
        return 0.0
    top_k = recommended_ids[:k]
    dcg = 0.0
    for idx, item_id in enumerate(top_k):
        rel = max(0.0, float(relevance_map.get(item_id, 0.0)))
        if rel > 0.0:
            dcg += (2.0**rel - 1.0) / math.log2(idx + 2.0)

    ideal_rels = sorted((max(0.0, float(r)) for r in relevance_map.values()), reverse=True)[:k]
    idcg = sum((2.0**rel - 1.0) / math.log2(idx + 2.0) for idx, rel in enumerate(ideal_rels) if rel > 0.0)
    if idcg <= 1e-12:
        return 0.0
    return dcg / idcg


def catalog_coverage(all_recommended: list[list[int]], total_catalog_size: int) -> float:
    if total_catalog_size <= 0:
        return 0.0
    unique_items = {item_id for rec_list in all_recommended for item_id in rec_list}
    return len(unique_items) / float(total_catalog_size)


def intra_list_diversity(recommended_ids: list[int], embeddings_by_id: dict[int, list[float]]) -> float:
    vecs = [
        np.asarray(embeddings_by_id[i], dtype=np.float32)
        for i in recommended_ids
        if i in embeddings_by_id and len(embeddings_by_id[i]) > 0
    ]
    if len(vecs) < 2:
        return 0.0
    sims: list[float] = []
    for i in range(len(vecs)):
        for j in range(i + 1, len(vecs)):
            n1 = float(np.linalg.norm(vecs[i]))
            n2 = float(np.linalg.norm(vecs[j]))
            if n1 > 1e-8 and n2 > 1e-8:
                sims.append(float(np.dot(vecs[i], vecs[j]) / (n1 * n2)))
    if not sims:
        return 0.0
    return max(0.0, 1.0 - (sum(sims) / len(sims)))


@dataclass(frozen=True)
class EvaluationReport:
    k: int
    num_users: int
    precision_at_k: float
    recall_at_k: float
    ndcg_at_k: float
    catalog_coverage: float
    intra_list_diversity: float


def summarize_evaluation(
    user_recommendations: list[list[int]],
    user_relevances: list[dict[int, float]],
    embeddings_by_id: dict[int, list[float]],
    total_catalog_size: int,
    k: int = 5,
) -> EvaluationReport:
    n = len(user_recommendations)
    if n == 0 or n != len(user_relevances):
        return EvaluationReport(k=k, num_users=0, precision_at_k=0.0, recall_at_k=0.0, ndcg_at_k=0.0, catalog_coverage=0.0, intra_list_diversity=0.0)

    precisions: list[float] = []
    recalls: list[float] = []
    ndcgs: list[float] = []
    diversities: list[float] = []

    for recs, rel_map in zip(user_recommendations, user_relevances):
        rel_ids = {aid for aid, score in rel_map.items() if score > 0.0}
        precisions.append(precision_at_k(recs, rel_ids, k))
        recalls.append(recall_at_k(recs, rel_ids, k))
        ndcgs.append(ndcg_at_k(recs, rel_map, k))
        diversities.append(intra_list_diversity(recs[:k], embeddings_by_id))

    return EvaluationReport(
        k=k,
        num_users=n,
        precision_at_k=round(sum(precisions) / n, 4),
        recall_at_k=round(sum(recalls) / n, 4),
        ndcg_at_k=round(sum(ndcgs) / n, 4),
        catalog_coverage=round(catalog_coverage([r[:k] for r in user_recommendations], total_catalog_size), 4),
        intra_list_diversity=round(sum(diversities) / n, 4),
    )


def format_report(name: str, report: EvaluationReport) -> dict[str, Any]:
    return {
        "model": name,
        "k": report.k,
        "num_users": report.num_users,
        f"precision@{report.k}": report.precision_at_k,
        f"recall@{report.k}": report.recall_at_k,
        f"ndcg@{report.k}": report.ndcg_at_k,
        "catalog_coverage": report.catalog_coverage,
        "intra_list_diversity": report.intra_list_diversity,
    }
