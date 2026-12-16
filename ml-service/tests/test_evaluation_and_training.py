import os
import tempfile
import unittest
from pathlib import Path

os.environ["NEXORA_EMBEDDING_BACKEND"] = "hashing"

from app.evaluation import (
    catalog_coverage,
    intra_list_diversity,
    ndcg_at_k,
    precision_at_k,
    recall_at_k,
)
from app.recommender import load_model_weights
from app.train_ranker import train_and_evaluate


class EvaluationAndTrainingTests(unittest.TestCase):
    def test_ranking_metrics_calculations(self):
        recs = [10, 20, 30, 40, 50]
        rel_ids = {10, 30, 60}
        rel_map = {10: 3.0, 20: 0.0, 30: 2.0, 40: 0.0, 50: 0.0, 60: 3.0}

        self.assertAlmostEqual(precision_at_k(recs, rel_ids, 5), 0.4)
        self.assertAlmostEqual(recall_at_k(recs, rel_ids, 5), 2.0 / 3.0)
        ndcg = ndcg_at_k(recs, rel_map, 5)
        self.assertGreater(ndcg, 0.5)
        self.assertLessEqual(ndcg, 1.0)
        self.assertAlmostEqual(catalog_coverage([[10, 20], [20, 30]], 10), 0.3)

        embs = {
            10: [1.0, 0.0],
            20: [0.0, 1.0],
        }
        self.assertAlmostEqual(intra_list_diversity([10, 20], embs), 1.0)

    def test_train_and_evaluate_exports_calibrated_weights_and_beats_popularity(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            out_path = Path(tmpdir) / "ranker_weights.json"
            artifact = train_and_evaluate(output_path=out_path, k=5)
            self.assertTrue(out_path.exists())
            self.assertGreater(artifact["validation_metrics"]["roc_auc"], 0.75)

            bench = {row["model"]: row for row in artifact["offline_benchmark"]}
            pop = bench["popularity_baseline"]
            hyb = bench["hybrid_mmr_ranker"]

            self.assertGreater(hyb["ndcg@5"], pop["ndcg@5"])
            self.assertGreater(hyb["precision@5"], pop["precision@5"])

            prev_env = os.environ.get("NEXORA_RANKER_WEIGHTS_PATH")
            try:
                os.environ["NEXORA_RANKER_WEIGHTS_PATH"] = str(out_path)
                weights, version = load_model_weights()
                self.assertEqual(version, "logreg-hybrid-mmr-v1")
                self.assertAlmostEqual(sum(weights.values()), 1.0, places=2)
            finally:
                if prev_env is None:
                    os.environ.pop("NEXORA_RANKER_WEIGHTS_PATH", None)
                else:
                    os.environ["NEXORA_RANKER_WEIGHTS_PATH"] = prev_env


if __name__ == "__main__":
    unittest.main()
