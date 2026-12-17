import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import Header from "../components/Header";
import Footer from "../components/Footer";
import Tag from "../components/Tag";
import { CATEGORY_GRADIENT, displayCategories, primaryCategory } from "../lib/categoryStyles";
import { useAuthSession } from "../lib/auth";
import { useArticles } from "../lib/store";
import {
  fetchBookmarks,
  fetchRecommendations,
  fetchUserPreferences,
  recordUserEvent,
  recordUserEventBatch,
} from "../lib/userApi";
import type {
  Article,
  BookmarkedArticle,
  RecommendedArticle,
  UserPreferences,
} from "../types";

function formatLabel(value?: string | null): string {
  if (!value) return "";
  return value
    .toLowerCase()
    .split("_")
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(" ");
}

function formatViews(n: number): string {
  if (n >= 1000) return `${(n / 1000).toFixed(1)}k`;
  return String(n);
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

export default function ForYouPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const { session } = useAuthSession();
  const { articles } = useArticles();
  const publishedArticles = articles.filter((a) => a.status === "PUBLISHED");

  const [query, setQuery] = useState("");
  const tabParam = searchParams.get("tab") === "bookmarks" ? "bookmarks" : "recommended";
  const [activeTab, setActiveTab] = useState<"recommended" | "bookmarks">(tabParam);

  useEffect(() => {
    setActiveTab(tabParam);
  }, [tabParam]);
  const [prefs, setPrefs] = useState<UserPreferences | null>(null);
  const [recommendations, setRecommendations] = useState<RecommendedArticle[]>([]);
  const [modelVersion, setModelVersion] = useState<string>("hybrid-mmr-v1");
  const [fallbackUsed, setFallbackUsed] = useState<boolean>(false);
  const [bookmarks, setBookmarks] = useState<BookmarkedArticle[]>([]);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [hoveredId, setHoveredId] = useState<number | null>(null);

  const loggedImpressionsRef = useRef<Set<number>>(new Set());

  const bookmarkedIds = useMemo(
    () => new Set(bookmarks.map((b) => b.id)),
    [bookmarks]
  );

  const loadFeed = useCallback(async (isManualRefresh = false) => {
    if (isManualRefresh) {
      setRefreshing(true);
    } else {
      setLoading(true);
    }
    setError(null);
    try {
      const [prefRes, recRes, bmRes] = await Promise.all([
        fetchUserPreferences(),
        fetchRecommendations(12),
        fetchBookmarks(0, 24),
      ]);
      setPrefs(prefRes);
      setRecommendations(recRes.items);
      setModelVersion(recRes.modelVersion);
      setFallbackUsed(recRes.fallbackUsed);
      setBookmarks(bmRes.items);

      // Log unique impressions for ML CTR & evaluation tracking
      const newImpressions = recRes.items
        .filter((item) => !loggedImpressionsRef.current.has(item.id))
        .slice(0, 30);

      if (newImpressions.length > 0) {
        newImpressions.forEach((item) => loggedImpressionsRef.current.add(item.id));
        void recordUserEventBatch(
          newImpressions.map((item) => ({
            articleId: item.id,
            eventType: "IMPRESSION",
          }))
        ).catch(() => {});
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load your personalized feed.");
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  useEffect(() => {
    void loadFeed(false);
  }, [loadFeed]);

  const handleSelectArticle = (article: Article) => {
    setQuery("");
    navigate(`/articles/${article.slug ?? article.id}`);
  };

  const handleToggleSave = async (item: RecommendedArticle) => {
    const isSaved = bookmarkedIds.has(item.id);
    if (isSaved) {
      setBookmarks((prev) => prev.filter((b) => b.id !== item.id));
    } else {
      setBookmarks((prev) => [
        {
          id: item.id,
          title: item.title,
          slug: item.slug,
          excerpt: item.excerpt,
          author: item.author ?? undefined,
          date: item.date ?? undefined,
          readTime: item.readTime ?? undefined,
          views: item.views,
          imagePath: item.imagePath,
          categories: item.categories,
        },
        ...prev,
      ]);
    }
    try {
      await recordUserEvent({
        articleId: item.id,
        eventType: isSaved ? "UNBOOKMARK" : "BOOKMARK",
      });
    } catch {
      void loadFeed(true);
    }
  };

  const handleDismiss = async (articleId: number) => {
    setRecommendations((prev) => prev.filter((item) => item.id !== articleId));
    try {
      await recordUserEvent({
        articleId,
        eventType: "DISMISS",
      });
    } catch {
      void loadFeed(true);
    }
  };

  const handleRemoveBookmark = async (articleId: number) => {
    setBookmarks((prev) => prev.filter((b) => b.id !== articleId));
    try {
      await recordUserEvent({
        articleId,
        eventType: "UNBOOKMARK",
      });
    } catch {
      void loadFeed(true);
    }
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

      <main className="mx-auto max-w-6xl px-4 py-8 sm:px-6">
        {/* Page Header */}
        <div className="mb-6 flex flex-wrap items-end justify-between gap-4 border-b border-slate-200 pb-6">
          <div>
            <p className="nexora-text-gradient font-mono text-xs font-semibold uppercase tracking-widest">
              Personalized Hub · @{session?.username}
            </p>
            <h1 className="mt-1 font-display text-3xl font-bold text-[#0B0F1A]">For You</h1>
            <p className="mt-1 text-sm text-slate-500">
              Ranked by your selected topics, reading characteristics, semantic similarity, and engagement signals.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => void loadFeed(true)}
              disabled={refreshing || loading}
              className="nexora-border-pill cursor-pointer rounded-md px-3.5 py-2 font-mono text-xs font-medium text-slate-700 shadow-sm disabled:opacity-50"
            >
              {refreshing ? "Refreshing…" : "Refresh feed"}
            </button>
            <Link
              to="/settings#preferences"
              className="nexora-btn rounded-md px-4 py-2 font-mono text-xs font-medium"
            >
              Edit preferences
            </Link>
          </div>
        </div>

        {loading ? (
          <div className="py-16 text-center font-mono text-sm text-slate-400">
            Ranking stories for your profile…
          </div>
        ) : error ? (
          <div className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
            {error}
          </div>
        ) : (
          <div className="space-y-6">
            {/* Onboarding CTA if not completed */}
            {prefs && !prefs.onboardingCompleted && (
              <div className="nexora-border-card-tinted flex flex-col justify-between gap-4 rounded-xl p-5 sm:flex-row sm:items-center">
                <div>
                  <h2 className="font-display text-base font-bold text-[#0B0F1A]">
                    Complete your 30-second personalization setup
                  </h2>
                  <p className="mt-0.5 text-sm text-slate-600">
                    Pick your preferred topics, reading depth, and technical level for sharper recommendations.
                  </p>
                </div>
                <Link
                  to="/preferences?onboarding=1"
                  className="nexora-btn shrink-0 rounded-md px-4 py-2 text-sm font-semibold"
                >
                  Choose preferences
                </Link>
              </div>
            )}

            {/* Active Characteristics Bar */}
            {prefs && (
              <section className="rounded-xl border border-slate-200 bg-white p-4 shadow-sm">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-[11px] uppercase tracking-widest text-slate-400">
                      Signals:
                    </span>
                    {prefs.categoryNames.length > 0 ? (
                      prefs.categoryNames.map((name) => <Tag key={name} category={name} />)
                    ) : (
                      <span className="font-mono text-xs text-slate-400">All topics</span>
                    )}
                    <span className="rounded-full bg-slate-100 px-2.5 py-0.5 font-mono text-[11px] text-slate-600">
                      {formatLabel(prefs.preferredDepth)}
                    </span>
                    <span className="rounded-full bg-slate-100 px-2.5 py-0.5 font-mono text-[11px] text-slate-600">
                      {formatLabel(prefs.preferredTechLevel)}
                    </span>
                    <span className="rounded-full bg-slate-100 px-2.5 py-0.5 font-mono text-[11px] text-slate-600">
                      {formatLabel(prefs.preferredMediaFormat)}
                    </span>
                  </div>

                  <span
                    className="font-mono text-[11px] text-slate-400"
                    title={
                      fallbackUsed
                        ? "Served by Java fallback ranker while ML service was unavailable"
                        : "Served by FastAPI + pgvector two-stage ML recommender"
                    }
                  >
                    Engine: {modelVersion}
                  </span>
                </div>
              </section>
            )}

            {/* Tab Bar */}
            <div className="flex items-center justify-between border-b border-slate-200">
              <div className="flex gap-6">
                <button
                  type="button"
                  onClick={() => {
                    setActiveTab("recommended");
                    setSearchParams({});
                  }}
                  className={`cursor-pointer border-b-2 pb-3 font-mono text-xs font-semibold uppercase tracking-wider transition ${
                    activeTab === "recommended"
                      ? "nexora-tab-active text-[#0B0F1A]"
                      : "border-transparent text-slate-400 hover:text-slate-700"
                  }`}
                >
                  Suggested ({recommendations.length})
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setActiveTab("bookmarks");
                    setSearchParams({ tab: "bookmarks" });
                  }}
                  className={`cursor-pointer border-b-2 pb-3 font-mono text-xs font-semibold uppercase tracking-wider transition ${
                    activeTab === "bookmarks"
                      ? "nexora-tab-active text-[#0B0F1A]"
                      : "border-transparent text-slate-400 hover:text-slate-700"
                  }`}
                >
                  Saved ({bookmarks.length})
                </button>
              </div>
            </div>

            {activeTab === "recommended" ? (
              recommendations.length === 0 ? (
                <div className="rounded-xl border border-dashed border-slate-300 bg-white/70 p-10 text-center">
                  <p className="font-display text-base font-semibold text-[#0B0F1A]">
                    You&apos;re all caught up
                  </p>
                  <p className="mt-1 text-sm text-slate-500">
                    No remaining unviewed recommendations right now. Browse the public feed or adjust your preferences.
                  </p>
                  <div className="mt-4 flex justify-center gap-3">
                    <Link
                      to="/"
                      className="rounded-md bg-[#0B0F1A] px-4 py-2 text-sm font-medium text-white hover:bg-[#1a2238]"
                    >
                      Public feed
                    </Link>
                    <Link
                      to="/preferences"
                      className="rounded-md border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:border-slate-300"
                    >
                      Tune preferences
                    </Link>
                  </div>
                </div>
              ) : (
                <div className="divide-y divide-slate-200 rounded-xl border border-slate-200 bg-white shadow-sm">
                  {recommendations.map((item, idx) => {
                    const isSaved = bookmarkedIds.has(item.id);
                    const safeImg = isSafeImage(item.imagePath) ? item.imagePath : null;
                    const isHovered = hoveredId === item.id;

                    return (
                      <article
                        key={item.id}
                        onMouseEnter={() => setHoveredId(item.id)}
                        onMouseLeave={() => setHoveredId(null)}
                        className="group relative flex flex-col gap-4 p-5 transition-colors hover:bg-slate-50/70 sm:flex-row sm:items-start sm:gap-5"
                      >
                        {/* Signature pulse line */}
                        <span
                          aria-hidden="true"
                          className={`absolute left-0 top-0 h-full w-[3px] transition-all duration-300 ${
                            isHovered ? "nexora-pulse-bar" : "bg-transparent"
                          }`}
                        />

                        {/* Thumbnail */}
                        <Link
                          to={`/articles/${item.slug}`}
                          className={`hidden h-20 w-28 shrink-0 items-center justify-center rounded-lg bg-gradient-to-br bg-cover bg-center sm:flex ${CATEGORY_GRADIENT[primaryCategory(item.categories)]}`}
                          style={safeImg ? { backgroundImage: `url(${safeImg})` } : undefined}
                        >
                          {!safeImg && (
                            <span className="font-display text-sm font-bold text-white/30 select-none">
                              {String(idx + 1).padStart(2, "0")}
                            </span>
                          )}
                        </Link>

                        {/* Body */}
                        <div className="min-w-0 flex-1">
                          <div className="mb-2 flex flex-wrap items-center gap-2">
                            {displayCategories(item.categories).slice(0, 3).map((cat) => (
                              <Tag key={cat} category={cat} />
                            ))}
                            <span className="nexora-border-card-tinted rounded-full px-2.5 py-0.5 font-mono text-[10px] font-semibold text-[#0B0F1A]">
                              {Math.round(Math.min(1, Math.max(0, item.score)) * 100)}% match
                            </span>
                            {item.date && (
                              <span className="font-mono text-[11px] text-slate-400">
                                {item.date}
                              </span>
                            )}
                          </div>

                          <Link to={`/articles/${item.slug}`} className="block">
                            <h3 className="font-display text-lg font-semibold leading-snug text-[#0B0F1A] transition-colors group-hover:text-[#3D5AFE]">
                              {item.title}
                            </h3>
                            <p className="mt-1 line-clamp-2 text-sm leading-relaxed text-slate-600">
                              {item.excerpt}
                            </p>
                          </Link>

                          {/* Explainability + NLP traits */}
                          <div className="mt-3 flex flex-wrap items-center gap-1.5">
                            {item.reasons.map((reason) => (
                              <span
                                key={reason}
                                className="rounded-md border border-slate-200 bg-slate-50 px-2 py-0.5 font-mono text-[11px] text-slate-600"
                              >
                                {reason}
                              </span>
                            ))}
                          </div>

                          <div className="mt-3 flex flex-wrap items-center justify-between gap-3">
                            <div className="flex flex-wrap items-center gap-2.5 font-mono text-[11px] text-slate-400">
                              <span>{item.readTime || formatLabel(item.readingDepth)}</span>
                              <span aria-hidden="true">·</span>
                              <span>{formatLabel(item.technicalLevel)}</span>
                              <span aria-hidden="true">·</span>
                              <span>{formatViews(item.views)} views</span>
                              <span aria-hidden="true">·</span>
                              <span>
                                {item.commentCount ?? 0} {(item.commentCount ?? 0) === 1 ? "comment" : "comments"}
                              </span>
                            </div>

                            <div className="flex items-center gap-2">
                              <button
                                type="button"
                                onClick={() => void handleToggleSave(item)}
                                className={`cursor-pointer rounded-full px-3 py-1 font-mono text-[11px] font-medium transition ${
                                  isSaved
                                    ? "nexora-btn"
                                    : "nexora-border-pill text-slate-700"
                                }`}
                              >
                                {isSaved ? "★ Saved" : "☆ Save"}
                              </button>
                              <button
                                type="button"
                                onClick={() => void handleDismiss(item.id)}
                                title="Hide and tell Nexora to show less like this"
                                className="cursor-pointer rounded-full border border-slate-200 bg-white px-3 py-1 font-mono text-[11px] text-slate-500 transition hover:border-red-200 hover:bg-red-50 hover:text-red-600"
                              >
                                Not interested
                              </button>
                            </div>
                          </div>
                        </div>
                      </article>
                    );
                  })}
                </div>
              )
            ) : bookmarks.length === 0 ? (
              <div className="rounded-xl border border-dashed border-slate-300 bg-white/70 p-10 text-center">
                <p className="font-mono text-sm text-slate-500">
                  No bookmarked stories yet. Click Save on any recommendation or article.
                </p>
              </div>
            ) : (
              <div className="divide-y divide-slate-200 rounded-xl border border-slate-200 bg-white shadow-sm">
                {bookmarks.map((item) => (
                  <div
                    key={item.id}
                    className="flex flex-col justify-between gap-3 px-5 py-4 transition-colors hover:bg-slate-50 sm:flex-row sm:items-center"
                  >
                    <Link to={`/articles/${item.slug}`} className="min-w-0 flex-1">
                      <div className="mb-1.5 flex flex-wrap items-center gap-2">
                        {item.categories.slice(0, 2).map((cat) => (
                          <Tag key={cat} category={cat} />
                        ))}
                        {item.date && (
                          <span className="font-mono text-[11px] text-slate-400">{item.date}</span>
                        )}
                      </div>
                      <h3 className="font-display text-base font-semibold text-[#0B0F1A] hover:text-[#3D5AFE]">
                        {item.title}
                      </h3>
                      <p className="mt-1 line-clamp-2 text-sm text-slate-500">{item.excerpt}</p>
                    </Link>

                    <button
                      type="button"
                      onClick={() => void handleRemoveBookmark(item.id)}
                      className="shrink-0 cursor-pointer rounded-full border border-slate-200 bg-white px-3 py-1 font-mono text-[11px] text-slate-500 hover:border-red-200 hover:text-red-600"
                    >
                      Remove
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </main>

      <Footer />
    </div>
  );
}
