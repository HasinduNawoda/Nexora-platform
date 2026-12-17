import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import Header from "../components/Header";
import Footer from "../components/Footer";
import Tag from "../components/Tag";
import { CATEGORY_GRADIENT, displayCategories, primaryCategory } from "../lib/categoryStyles";
import { useArticles } from "../lib/store";
import { fetchReadingHistory } from "../lib/userApi";
import type { Article, ReadingHistoryItem } from "../types";

function formatEventLabel(item: ReadingHistoryItem): string {
  if (item.completed) return "Completed";
  switch (item.lastEventType) {
    case "BOOKMARK":
      return "Bookmarked";
    case "LIKE":
      return "Liked";
    case "COMMENT":
      return "Commented";
    default:
      return "Read";
  }
}

function formatDateTime(iso?: string | null): string {
  if (!iso) return "";
  try {
    return new Date(iso).toLocaleString(undefined, {
      month: "short",
      day: "numeric",
      hour: "2-digit",
      minute: "2-digit",
    });
  } catch {
    return "";
  }
}

function isSafeImage(raw?: string | null): boolean {
  if (!raw) return false;
  const trimmed = raw.trim();
  if (trimmed.startsWith("/")) return true;
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === "https:" || parsed.protocol === "http:";
  } catch {
    return false;
  }
}

export default function ReadingHistoryPage() {
  const navigate = useNavigate();
  const { articles } = useArticles();
  const publishedArticles = articles.filter((a) => a.status === "PUBLISHED");

  const [query, setQuery] = useState("");
  const [items, setItems] = useState<ReadingHistoryItem[]>([]);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadHistory = useCallback(async (targetPage: number) => {
    setLoading(true);
    setError(null);
    try {
      const res = await fetchReadingHistory(targetPage, 15);
      setItems(res.items);
      setPage(res.page);
      setTotalPages(res.totalPages);
      setTotalElements(res.totalElements);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load reading history.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadHistory(0);
  }, [loadHistory]);

  const handleSelectArticle = (article: Article) => {
    setQuery("");
    navigate(`/articles/${article.slug ?? article.id}`);
  };

  return (
    <div className="min-h-screen bg-[#F7F8FA]">
      <Header
        activeCategory="All"
        onCategoryChange={(cat) => navigate(cat === "All" ? "/" : `/?category=${cat}`)}
        query={query}
        onQueryChange={setQuery}
        articles={publishedArticles}
        onSelectArticle={handleSelectArticle}
      />

      <main className="mx-auto max-w-5xl px-4 py-10 sm:px-6">
        <div className="mb-8 flex flex-wrap items-end justify-between gap-4 border-b border-slate-200 pb-6">
          <div>
            <p className="nexora-text-gradient font-mono text-xs font-semibold uppercase tracking-widest">
              Activity Log
            </p>
            <h1 className="mt-1 font-display text-3xl font-bold text-[#0B0F1A]">
              Reading History
            </h1>
            <p className="mt-1 text-sm text-slate-500">
              Stories you have opened, completed, liked, or commented on ({totalElements} total).
            </p>
          </div>
          <Link
            to="/for-you"
            className="nexora-border-pill rounded-md px-3.5 py-2 font-mono text-xs font-medium text-slate-700"
          >
            ← Back to For You
          </Link>
        </div>

        {loading ? (
          <div className="rounded-xl border border-slate-200 bg-white p-12 text-center font-mono text-sm text-slate-400">
            Loading your reading history…
          </div>
        ) : error ? (
          <div className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
            {error}
          </div>
        ) : items.length === 0 ? (
          <div className="rounded-xl border border-dashed border-slate-300 bg-white/80 p-12 text-center">
            <p className="font-display text-base font-semibold text-[#0B0F1A]">
              No reading history yet
            </p>
            <p className="mt-1 text-sm text-slate-500">
              Open and read stories while signed in to track your reading history here.
            </p>
            <div className="mt-5 flex justify-center gap-3">
              <Link to="/" className="nexora-btn rounded-md px-4 py-2 text-sm font-medium">
                Explore stories
              </Link>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="divide-y divide-slate-200 rounded-xl border border-slate-200 bg-white shadow-sm">
              {items.map((item) => {
                const safeImg = isSafeImage(item.imagePath) ? item.imagePath : null;
                const badge = formatEventLabel(item);
                const when = formatDateTime(item.lastInteractedAt);
                const commentsCount = item.commentCount ?? 0;

                return (
                  <article
                    key={item.id}
                    className="group relative flex flex-col gap-4 p-5 transition-colors hover:bg-slate-50/70 sm:flex-row sm:items-center sm:justify-between"
                  >
                    <div className="flex min-w-0 flex-1 items-start gap-4">
                      <Link
                        to={`/articles/${item.slug}`}
                        className="relative h-20 w-28 shrink-0 overflow-hidden rounded-lg bg-slate-100"
                      >
                        {safeImg ? (
                          <img
                            src={safeImg}
                            alt={item.title}
                            className="h-full w-full object-cover transition-transform duration-300 group-hover:scale-105"
                          />
                        ) : (
                          <div
                            className={`h-full w-full bg-gradient-to-br ${
                              CATEGORY_GRADIENT[primaryCategory(item.categories)] ?? "from-slate-800 to-slate-950"
                            }`}
                          />
                        )}
                      </Link>

                      <div className="min-w-0 flex-1">
                        <div className="mb-1.5 flex flex-wrap items-center gap-2">
                          {displayCategories(item.categories).map((cat) => (
                            <Tag key={cat} category={cat} />
                          ))}
                          <span
                            className={`rounded-full px-2 py-0.5 font-mono text-[10px] font-semibold ${
                              item.completed
                                ? "nexora-border-card-tinted text-[#0B0F1A]"
                                : "bg-slate-100 text-slate-600"
                            }`}
                          >
                            {badge}
                            {typeof item.scrollPercent === "number" && item.scrollPercent > 0
                              ? ` · ${item.scrollPercent}%`
                              : ""}
                          </span>
                        </div>

                        <Link to={`/articles/${item.slug}`} className="block">
                          <h2 className="font-display text-lg font-semibold leading-snug text-[#0B0F1A] transition-colors group-hover:text-[#3D5AFE]">
                            {item.title}
                          </h2>
                        </Link>
                        <p className="mt-1 line-clamp-2 text-sm text-slate-500">{item.excerpt}</p>
                        <div className="mt-2 flex flex-wrap items-center gap-3 font-mono text-xs text-slate-400">
                          {when && <span>Last opened {when}</span>}
                          {item.readTime && (
                            <>
                              <span aria-hidden="true">·</span>
                              <span>{item.readTime}</span>
                            </>
                          )}
                          <span aria-hidden="true">·</span>
                          <span>{item.views} views</span>
                          <span aria-hidden="true">·</span>
                          <span>
                            {commentsCount} {commentsCount === 1 ? "comment" : "comments"}
                          </span>
                        </div>
                      </div>
                    </div>

                    <Link
                      to={`/articles/${item.slug}`}
                      className="nexora-border-pill shrink-0 self-start rounded-md px-3.5 py-1.5 font-mono text-xs font-medium text-[#0B0F1A] sm:self-center"
                    >
                      Read again →
                    </Link>
                  </article>
                );
              })}
            </div>

            {totalPages > 1 && (
              <div className="flex items-center justify-between pt-2 font-mono text-xs text-slate-500">
                <button
                  type="button"
                  disabled={page <= 0 || loading}
                  onClick={() => void loadHistory(page - 1)}
                  className="nexora-border-pill cursor-pointer rounded-md px-3 py-1.5 disabled:cursor-not-allowed disabled:opacity-40"
                >
                  Previous
                </button>
                <span>
                  Page {page + 1} of {totalPages}
                </span>
                <button
                  type="button"
                  disabled={page + 1 >= totalPages || loading}
                  onClick={() => void loadHistory(page + 1)}
                  className="nexora-border-pill cursor-pointer rounded-md px-3 py-1.5 disabled:cursor-not-allowed disabled:opacity-40"
                >
                  Next
                </button>
              </div>
            )}
          </div>
        )}
      </main>

      <Footer />
    </div>
  );
}
