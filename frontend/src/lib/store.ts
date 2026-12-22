import type { Article, ContentBlock } from "../types";
import { api } from "./api";
import { useEffect, useState } from "react";

const CHANGE_EVENT = "nexora-articles-changed";
function notifyChange() {
  window.dispatchEvent(new Event(CHANGE_EVENT));
}
export function subscribe(callback: () => void): () => void {
  window.addEventListener(CHANGE_EVENT, callback);
  return () => window.removeEventListener(CHANGE_EVENT, callback);
}

// ---- Backend <-> Frontend shape conversion ----

interface BackendArticle {
  id: number;
  title: string;
  slug: string;
  excerpt: string;
  content: string; // JSON-encoded ContentBlock[]
  author: string;
  date: string;
  readTime: string;
  views: number;
  commentCount?: number | null;
  featured: boolean;
  status: "DRAFT" | "PUBLISHED";
  imagePath: string | null;
  metaTitle: string | null;
  metaDescription: string | null;
  categories: { id: number; name: string }[];
}

function formatViews(n: number): string {
  if (n >= 1000) return `${(n / 1000).toFixed(1)}k`;
  return String(n);
}

function formatDate(iso: string): string {
  try {
    return new Date(iso).toLocaleDateString("en-US", { month: "short", day: "numeric", year: "numeric" });
  } catch {
    return iso;
  }
}

function computeReadTime(blocks: ContentBlock[]): string {
  const words = blocks
    .filter((b): b is Extract<ContentBlock, { text: string }> => "text" in b)
    .reduce((sum, b) => sum + (b.text.trim() ? b.text.trim().split(/\s+/).length : 0), 0);
  return `${Math.max(1, Math.ceil(words / 200))} min`;
}

function toFrontend(b: BackendArticle): Article {
  let content: ContentBlock[] = [];
  try {
    content = JSON.parse(b.content);
  } catch {
    content = [{ id: crypto.randomUUID(), type: "paragraph", text: b.content }];
  }
  return {
    id: b.id,
    index: "", // filled in after sorting in fetchArticles/getArticleBySlug
    categories: b.categories?.map((c) => c.name) ?? [],
    categoryIds: b.categories?.map((c) => c.id) ?? [],
    title: b.title,
    slug: b.slug,
    excerpt: b.excerpt,
    content,
    author: b.author,
    date: formatDate(b.date),
    readTime: b.readTime?.trim() || computeReadTime(content),
    views: formatViews(b.views),
    commentCount: b.commentCount ?? 0,
    featured: b.featured,
    status: b.status,
    imagePath: b.imagePath ?? undefined,
    metaTitle: b.metaTitle ?? undefined,
    metaDescription: b.metaDescription ?? undefined,
  };
}

// ---- Reads ----

let cache: Article[] = [];

function withSequentialIndices(list: Article[]): Article[] {
  return list.map((a, i) => ({ ...a, index: String(i + 1).padStart(2, "0") }));
}

export async function fetchArticles(): Promise<Article[]> {
  const isAdminPath = typeof window !== "undefined" && window.location.pathname.startsWith("/admin");
  const raw = await api.get<BackendArticle[]>(isAdminPath ? "/articles" : "/articles?summary=true");
  const sorted = raw.map(toFrontend).sort((a, b) => b.id - a.id);
  cache = withSequentialIndices(sorted);
  notifyChange();
  return cache;
}

export function getArticles(): Article[] {
  return cache;
}

export async function getArticleBySlug(slug: string): Promise<Article | undefined> {
  try {
    const raw = await api.get<BackendArticle>(`/articles/${encodeURIComponent(slug)}`);
    const article = toFrontend(raw);
    // Reuse the index already assigned in the cached list (if present) so a
    // single-article fetch shows the same number as it does in listings,
    // rather than a blank/DB-id-based one.
    const cached = cache.find((a) => a.id === article.id);
    return cached ? { ...article, index: cached.index } : article;
  } catch {
    return undefined;
  }
}

/** React hook: components use this instead of getArticles() directly. */
export function useArticles() {
  const [articles, setArticles] = useState<Article[]>(cache);
  const [loading, setLoading] = useState(cache.length === 0);

  useEffect(() => {
    fetchArticles()
      .then(setArticles)
      .finally(() => setLoading(false));
    return subscribe(() => setArticles(cache));
  }, []);

  return { articles, loading };
}

// ---- Writes ----

export interface ArticleInput {
  id?: number;
  title: string;
  slug?: string;
  categoryIds: number[];
  excerpt: string;
  content: ContentBlock[];
  author?: string;
  status: Article["status"];
  metaTitle?: string;
  metaDescription?: string;
  imagePath?: string | null;
}

export async function saveArticle(input: ArticleInput): Promise<Article> {
  const body = {
    title: input.title,
    slug: input.slug,
    excerpt: input.excerpt,
    content: JSON.stringify(input.content),
    author: input.author,
    status: input.status,
    metaTitle: input.metaTitle,
    metaDescription: input.metaDescription,
    imagePath: input.imagePath,
    readTime: computeReadTime(input.content),
    date: new Date().toISOString().split("T")[0],
    // The backend links articles to categories by id (Article.categories is
    // a @ManyToMany to Category). Sending {id} placeholders is enough — the
    // backend re-resolves the real entities from these ids.
    categories: input.categoryIds.map((id) => ({ id })),
  };

  const raw = input.id
    ? await api.put<BackendArticle>(`/articles/${input.id}`, body)
    : await api.post<BackendArticle>("/articles", body);

  const result = toFrontend(raw);
  await fetchArticles();
  return result;
}

export async function deleteArticle(id: number): Promise<void> {
  await api.delete(`/articles/${id}`);
  await fetchArticles();
}