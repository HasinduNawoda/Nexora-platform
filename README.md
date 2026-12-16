# Nexora — AI & Technology News Platform + Hybrid ML Recommender

**Nexora** is a full-stack AI & Technology news publishing platform featuring a public editorial feed, a role-isolated Admin CMS with Gmail newsletter ingestion, an integrated Gemini AI reading assistant (**Ema**), and a two-stage **FastAPI + `pgvector` ML recommendation engine** powering personalized `/for-you` feeds.

---

## Architecture Overview

```mermaid
flowchart LR
  Browser["React 19 + TypeScript SPA"] --> Edge["Cloudflare Worker / Nginx Proxy"]
  Edge --> API["Spring Boot 3.5 API (Java 21)"]
  API --> PG["PostgreSQL 16 + pgvector + tsvector GIN"]
  API --> ML["FastAPI ML Service (fastembed + scikit-learn)"]
  API --> Gemini["Gemini API + Google Search Grounding"]
  API --> Gmail["Gmail OAuth2 API"]
  API --> Cloud["Cloudinary Media CDN"]
```

### Repository Structure
* `frontend/` — React 19, TypeScript, Vite 8, Tailwind CSS v4, Framer Motion, Cloudflare Workers (`worker.ts`, `wrangler.jsonc`), and portable Nginx container (`frontend/Dockerfile`).
* `backend/` — Spring Boot 3.5.16 (Java 21), Spring Security (RBAC JWT), JPA, native PostgreSQL `tsvector` + `pgvector` HNSW indexing, and security hardening.
* `ml-service/` — Python 3.12 FastAPI microservice for ONNX transformer embeddings (`fastembed`), automated article NLP profiling, Stage-2 `scikit-learn` + MMR ranking, and offline evaluation.
* `.github/workflows/` — Automated CI (`ci.yml`) and multi-container GHCR + Cloudflare/VPS CD (`cd.yml`).

---

## Key Engineering Highlights

### 1. AI/ML — Two-Stage Recommender & Grounded AI Assistant
* **Personalized `/for-you` Pipeline:**
  * **Automatic NLP Profiling:** Extracts reading depth (`QUICK_BRIEF`, `STANDARD`, `DEEP_DIVE`), technical complexity (`FOUNDATIONAL`, `PRACTITIONER`, `DEEP_RESEARCH`), and media format (`TEXT_FOCUSED`, `VIDEO_HEAVY`, `AUDIO_FRIENDLY`, `BALANCED`) directly from article block JSON.
  * **Stage 1 (Retrieval):** PostgreSQL `pgvector` HNSW cosine similarity search (`<=>`) over 384-dim `BAAI/bge-small-en-v1.5` embeddings combined with recent published recall, excluding dismissed/completed items.
  * **Stage 2 (Re-Ranking + Diversity):** Time-decayed user profile vectors (14-day half-life) + calibrated `scikit-learn` `LogisticRegression` ranking weights + **Maximal Marginal Relevance (MMR)** re-ranking ($\lambda = 0.78$) with human-readable match reasons and automatic Java fallback (`java-fallback-v1`) if the ML container is offline.
* **Offline Evaluation (`ml-service/app/train_ranker.py`):**
  * Reproducible 40-user offline benchmark (570 validation pairs, **ROC-AUC `0.7961`**):

| Ranker | Precision@5 | Recall@5 | NDCG@5 | Catalog Coverage | Intra-List Diversity |
| :--- | :---: | :---: | :---: | :---: | :---: |
| Popularity Baseline | 0.4000 | 0.0880 | 0.2626 | 0.1167 | 0.7896 |
| Pure Semantic Cosine | 0.8800 | 0.1961 | 0.6392 | 0.9167 | 0.5597 |
| **Hybrid + MMR Ranker** | **0.8850** | **0.1968** | **0.7696** | **0.9500** | **0.7151** |

* **Ema AI Reading Assistant:** Context-aware Gemini assistant using PostgreSQL `tsvector` + GIN cross-article search, Google Search grounding with 429 fallback, `Semaphore` concurrency bulkhead, and interactive *"Highlight & Ask Ema"* quote attachment.

### 2. Application Security & RBAC
* **Fail-Closed Role Isolation:** Separate `ADMIN` and `USER` JWT claims enforced across `SecurityConfig`, `JwtFilter`, and `ArticleController` (preventing reader accounts from viewing `DRAFT` articles or accessing `/api/admin/**`).
* **Server-Side Token Revocation:** `/api/auth/logout` revokes JWT SHA-256 hashes until natural expiration.
* **Active Threat Defense:** Timing-safe dummy BCrypt checks, per-`(IP + username)` brute-force lockouts, decoy honeypot routes (`/wp-login.php`, `/.env`, `/actuator/heapdump`, etc.), hidden form-field traps, and IP quarantine (`LoginSecurityService`).
* **Data & Input Hardening:** AES-256-GCM encryption at rest for Gmail OAuth tokens, sliding-window rate limiters on chat and telemetry endpoints, MIME/extension validation on media uploads, and prompt-injection delimiter escaping.

### 3. DevOps, Cloud & CI/CD
* **Portable Multi-Service Stack:** `docker-compose.yml` orchestrates `pgvector/pgvector:pg16`, `ml-service`, `backend`, and `frontend` with non-root containers, healthchecks, graceful shutdown, and internal-only ML networking.
* **Automated CI/CD:**
  * [`ci.yml`](.github/workflows/ci.yml): Java 21 Maven tests against a live `pgvector` service container, Node 22 `oxlint` + `tsc` + `vite build`, Python `pytest` + `train_ranker` offline benchmark gate, and Docker Buildx verification.
  * [`cd.yml`](.github/workflows/cd.yml): Pushes multi-service container images to GHCR (`ghcr.io`) and supports gated Cloudflare Workers (`wrangler deploy`) and VPS Docker rollouts.

---

## Quick Start (Docker Compose)

```bash
cp .env.example .env
# Edit .env with strong DB_PASSWORD, JWT_SECRET (min 32 chars), ADMIN_PASSWORD, and ML_INTERNAL_TOKEN
docker compose up --build
```

Services:
* **Frontend (Nginx SPA + `/api` proxy):** `http://localhost:3000`
* **Backend API + Health probe:** `http://localhost:8080/actuator/health`
* **PostgreSQL (`pgvector`):** `127.0.0.1:5432`
* **ML Service:** Internal `nexora-net:8000` only (not exposed externally)

---

## Local Development & Testing

```bash
# Backend tests (excludes context-load test if no local Postgres is running)
cd backend && ./mvnw -B test

# Frontend lint, typecheck & build
cd frontend && npm ci && npm run lint && npm run build

# ML service tests & offline ranker benchmark
cd ml-service && NEXORA_EMBEDDING_BACKEND=hashing pytest -v
cd ml-service && NEXORA_EMBEDDING_BACKEND=hashing python -m app.train_ranker
```
