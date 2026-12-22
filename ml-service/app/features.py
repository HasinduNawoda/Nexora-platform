from __future__ import annotations

import json
import math
import re
from dataclasses import dataclass

_HTML_TAG_RE = re.compile(r"<[^>]+>")
_WHITESPACE_RE = re.compile(r"\s+")
_WORD_RE = re.compile(r"[A-Za-z0-9_+#.-]+")
_SENTENCE_RE = re.compile(r"[.!?]+")

_DEEP_RESEARCH_TERMS = frozenset({
    "transformer", "attention", "backpropagation", "gradient", "quantization",
    "latency", "throughput", "benchmark", "ablation", "eigenvalue", "kernel",
    "cuda", "tensor", "inference", "distillation", "rlhf", "lora", "hnsw",
    "cryptographic", "elliptic", "zero-knowledge", "consensus", "byzantine",
    "compiler", "llvm", "simd", "lock-free", "memory-safety", "formal",
    "theorem", "arxiv", "parameter", "flops", "perplexity", "tokenizer",
})

_PRACTITIONER_TERMS = frozenset({
    "api", "sdk", "docker", "kubernetes", "postgres", "pgvector", "typescript",
    "react", "spring", "fastapi", "pipeline", "ci/cd", "deploy", "container",
    "jwt", "oauth", "encryption", "endpoint", "microservice", "cache", "index",
    "latency", "monitoring", "schema", "migration", "cli", "git", "benchmark",
    "repository", "python", "java", "rust", "linux", "terraform", "cloud",
})


@dataclass(frozen=True)
class ArticleFeatures:
    plain_text: str
    word_count: int
    estimated_read_minutes: int
    reading_depth: str
    technical_level: str
    media_format: str
    has_video: bool
    has_audio: bool
    image_count: int


def _strip_html(raw: str) -> str:
    return _WHITESPACE_RE.sub(" ", _HTML_TAG_RE.sub(" ", raw or "")).strip()


def _parse_read_time_minutes(read_time: str | None, word_count: int) -> int:
    if read_time:
        match = re.search(r"(\d+)", read_time)
        if match:
            return max(1, min(120, int(match.group(1))))
    return max(1, math.ceil(word_count / 200))


def _classify_reading_depth(minutes: int) -> str:
    if minutes <= 3:
        return "QUICK_BRIEF"
    if minutes <= 7:
        return "STANDARD"
    return "DEEP_DIVE"


def _classify_media_format(video_count: int, audio_count: int, image_count: int, text_blocks: int) -> str:
    if audio_count > 0 and audio_count >= video_count:
        return "AUDIO_FRIENDLY"
    if video_count > 0:
        return "VIDEO_HEAVY"
    if text_blocks >= 2 and image_count <= 1:
        return "TEXT_FOCUSED"
    return "BALANCED"


def _classify_technical_level(text: str, words: list[str]) -> str:
    if not words:
        return "FOUNDATIONAL"

    lower_words = [w.lower().strip(".,:;!?()[]{}\"'") for w in words]
    total = len(lower_words)
    deep_hits = sum(1 for w in lower_words if w in _DEEP_RESEARCH_TERMS)
    prac_hits = sum(1 for w in lower_words if w in _PRACTITIONER_TERMS)

    deep_ratio = deep_hits / total
    prac_ratio = prac_hits / total

    sentences = [s for s in _SENTENCE_RE.split(text) if s.strip()]
    avg_sentence_len = total / max(1, len(sentences))
    long_word_ratio = sum(1 for w in lower_words if len(w) >= 8) / total

    if deep_hits >= 3 or deep_ratio >= 0.025 or (prac_ratio + deep_ratio >= 0.05 and avg_sentence_len >= 18):
        return "DEEP_RESEARCH"
    if prac_hits >= 2 or prac_ratio >= 0.015 or long_word_ratio >= 0.24:
        return "PRACTITIONER"
    return "FOUNDATIONAL"


def extract_article_features(
    title: str,
    excerpt: str | None,
    raw_content: str,
    read_time: str | None = None,
) -> ArticleFeatures:
    parts: list[str] = [_strip_html(title)]
    if excerpt:
        parts.append(_strip_html(excerpt))

    video_count = 0
    audio_count = 0
    image_count = 0
    text_blocks = 0

    trimmed = (raw_content or "").strip()
    parsed_blocks = False
    if trimmed.startswith("["):
        try:
            blocks = json.loads(trimmed)
            if isinstance(blocks, list):
                parsed_blocks = True
                for block in blocks:
                    if not isinstance(block, dict):
                        continue
                    btype = str(block.get("type", "")).lower()
                    if btype in ("heading", "paragraph"):
                        text = _strip_html(str(block.get("text", "")))
                        if text:
                            parts.append(text)
                            text_blocks += 1
                    elif btype == "image":
                        image_count += 1
                        caption = _strip_html(str(block.get("caption", "")))
                        if caption:
                            parts.append(caption)
                    elif btype == "video":
                        video_count += 1
                        caption = _strip_html(str(block.get("caption", "")))
                        if caption:
                            parts.append(caption)
                    elif btype == "audio":
                        audio_count += 1
                        caption = _strip_html(str(block.get("caption", "")))
                        if caption:
                            parts.append(caption)
        except (ValueError, TypeError, RecursionError):
            parsed_blocks = False

    if not parsed_blocks and trimmed:
        parts.append(_strip_html(trimmed))
        text_blocks = max(1, text_blocks)

    plain_text = _WHITESPACE_RE.sub(" ", " ".join(p for p in parts if p)).strip()
    words = _WORD_RE.findall(plain_text)
    word_count = len(words)
    estimated_minutes = _parse_read_time_minutes(read_time, word_count)

    return ArticleFeatures(
        plain_text=plain_text,
        word_count=word_count,
        estimated_read_minutes=estimated_minutes,
        reading_depth=_classify_reading_depth(estimated_minutes),
        technical_level=_classify_technical_level(plain_text, words),
        media_format=_classify_media_format(video_count, audio_count, image_count, text_blocks),
        has_video=video_count > 0,
        has_audio=audio_count > 0,
        image_count=image_count,
    )
