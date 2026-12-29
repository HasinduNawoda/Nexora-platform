import { useEffect, useRef, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import type { Article, ArticleComment, CategoryFilter } from "../types";
import { fetchArticles, getArticleBySlug, useArticles } from "../lib/store";
import { CATEGORY_GRADIENT, primaryCategory, displayCategories, safeImageUrl } from "../lib/categoryStyles";
import Header from "../components/Header";
import Footer from "../components/Footer";
import Tag from "../components/Tag";
import ArticleBody from "../components/ArticleBody";
import { FollowArticleCard } from "../components/FollowModal";
import loadingGif from "../assets/loading.gif";
import { useEma } from "../lib/useEma";
import { useAuthSession } from "../lib/auth";
import {
  deleteArticleComment,
  fetchArticleComments,
  fetchUserArticleState,
  postArticleComment,
  recordUserEvent,
} from "../lib/userApi";
import HighlightAskPill from "../components/chat/HighlightAskPill";

function formatCommentError(err: unknown, fallback: string): string {
  if (!(err instanceof Error) || !err.message) return fallback;
  try {
    const parsed = JSON.parse(err.message) as Record<string, unknown>;
    if (parsed && typeof parsed.error === "string" && parsed.error.trim().length > 0) {
      return parsed.error;
    }
  } catch {
    // Plain-text error message; fall through.
  }
  return err.message;
}

export default function ArticlePage() {
  const { slug } = useParams<{ slug: string }>();
  const navigate = useNavigate();

  // Same live-loaded, store-backed list the homepage uses, so search
  // suggestions and category links from this page stay accurate too.
  const { articles } = useArticles();
  const allArticles = articles.filter((a) => a.status === "PUBLISHED");

  const [article, setArticle] = useState<Article | undefined>(undefined);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    if (!slug) {
      setArticle(undefined);
      setLoading(false);
      return;
    }
    setLoading(true);
    getArticleBySlug(slug)
      .then(setArticle)
      .finally(() => setLoading(false));
  }, [slug]);

  useEffect(() => {
    if (loading) {
      document.title = "Loading… — Nexora";
      return;
    }
    document.title = article ? `${article.metaTitle || article.title} — Nexora` : "Article not found — Nexora";
  }, [article, loading]);

  const { setActiveArticle } = useEma();
  const { session } = useAuthSession();
  const articleContentRef = useRef<HTMLElement>(null);
  const clickedArticleIdRef = useRef<number | null>(null);
  const completedArticleIdRef = useRef<number | null>(null);

  const [bookmarked, setBookmarked] = useState(false);
  const [liked, setLiked] = useState(false);
  const [actionBusy, setActionBusy] = useState(false);

  const [comments, setComments] = useState<ArticleComment[]>([]);
  const [commentPage, setCommentPage] = useState(0);
  const [commentTotalPages, setCommentTotalPages] = useState(0);
  const [commentTotal, setCommentTotal] = useState<number | null>(null);
  const [commentsLoading, setCommentsLoading] = useState(false);
  const [commentInput, setCommentInput] = useState("");
  const [commentSubmitting, setCommentSubmitting] = useState(false);
  const [commentError, setCommentError] = useState<string | null>(null);
  const [deletingCommentId, setDeletingCommentId] = useState<number | null>(null);
  const [replyingTo, setReplyingTo] = useState<{ rootId: number; targetId: number; username: string } | null>(null);
  const [replyInput, setReplyInput] = useState("");
  const [replySubmitting, setReplySubmitting] = useState(false);

  useEffect(() => {
    if (article?.slug && article.status !== "DRAFT") {
      setActiveArticle({ id: article.id, slug: article.slug, title: article.title });
    } else {
      setActiveArticle(null);
    }
    return () => setActiveArticle(null);
  }, [article?.id, article?.slug, article?.title, article?.status, setActiveArticle]);

  // Reader telemetry & persisted Bookmark/Like state
  useEffect(() => {
    if (session?.role !== "USER" || !article || article.status !== "PUBLISHED") {
      setBookmarked(false);
      setLiked(false);
      return;
    }

    const articleId = article.id;
    let cancelled = false;

    fetchUserArticleState(articleId)
      .then((state) => {
        if (!cancelled) {
          setBookmarked(state.bookmarked);
          setLiked(state.liked);
          if (state.completed) {
            completedArticleIdRef.current = articleId;
          }
        }
      })
      .catch(() => {});

    if (clickedArticleIdRef.current !== articleId) {
      clickedArticleIdRef.current = articleId;
      void recordUserEvent({ articleId, eventType: "CLICK" }).catch(() => {});
    }

    // Track active dwell seconds + max scroll percentage to detect genuine read completions
    let dwellSeconds = 0;
    let maxScrollPercent = 0;

    const updateScroll = () => {
      const doc = document.documentElement;
      const scrollable = doc.scrollHeight - window.innerHeight;
      const pct = scrollable <= 0 ? 100 : Math.min(100, Math.round((window.scrollY / scrollable) * 100));
      if (pct > maxScrollPercent) {
        maxScrollPercent = pct;
      }
      if (
        maxScrollPercent >= 60 &&
        dwellSeconds >= 20 &&
        completedArticleIdRef.current !== articleId
      ) {
        completedArticleIdRef.current = articleId;
        void recordUserEvent({
          articleId,
          eventType: "READ_COMPLETE",
          dwellSeconds,
          scrollPercent: maxScrollPercent,
        }).catch(() => {});
      }
    };

    const timer = window.setInterval(() => {
      if (document.visibilityState === "visible") {
        dwellSeconds += 1;
        updateScroll();
      }
    }, 1000);

    window.addEventListener("scroll", updateScroll, { passive: true });
    updateScroll();

    return () => {
      cancelled = true;
      window.clearInterval(timer);
      window.removeEventListener("scroll", updateScroll);
    };
  }, [article, session?.role]);

  const activeSlug = article?.slug ?? slug;

  useEffect(() => {
    if (!activeSlug) return;
    let cancelled = false;
    setCommentTotal(null);
    setCommentsLoading(true);
    setCommentError(null);
    setReplyingTo(null);
    setReplyInput("");

    fetchArticleComments(activeSlug, 0, 10)
      .then((res) => {
        if (cancelled) return;
        setComments(res.items);
        setCommentPage(res.page);
        setCommentTotalPages(res.totalPages);
        setCommentTotal(res.totalComments ?? res.totalElements);
      })
      .catch(() => {
        if (!cancelled) setCommentError("Could not load comments.");
      })
      .finally(() => {
        if (!cancelled) setCommentsLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [activeSlug]);

  const loadCommentsPage = async (targetPage: number) => {
    if (!activeSlug || commentsLoading) return;
    setCommentsLoading(true);
    setCommentError(null);
    try {
      const res = await fetchArticleComments(activeSlug, targetPage, 10);
      setComments(res.items);
      setCommentPage(res.page);
      setCommentTotalPages(res.totalPages);
      setCommentTotal(res.totalComments ?? res.totalElements);
    } catch {
      setCommentError("Could not load comments.");
    } finally {
      setCommentsLoading(false);
    }
  };

  const handlePostComment = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!activeSlug || !session || commentSubmitting) return;
    const trimmed = commentInput.trim();
    if (!trimmed) {
      setCommentError("Comment cannot be empty.");
      return;
    }
    if (trimmed.length > 1000) {
      setCommentError("Comment must be 1000 characters or fewer.");
      return;
    }
    setCommentSubmitting(true);
    setCommentError(null);
    try {
      await postArticleComment(activeSlug, trimmed);
      setCommentInput("");
      const res = await fetchArticleComments(activeSlug, 0, 10);
      setComments(res.items);
      setCommentPage(res.page);
      setCommentTotalPages(res.totalPages);
      setCommentTotal(res.totalComments ?? res.totalElements);
      void fetchArticles();
    } catch (err) {
      setCommentError(formatCommentError(err, "Failed to post comment."));
    } finally {
      setCommentSubmitting(false);
    }
  };

  const handleOpenReply = (rootId: number, targetId: number, username: string) => {
    setCommentError(null);
    setReplyingTo((prev) =>
      prev && prev.targetId === targetId ? null : { rootId, targetId, username }
    );
    setReplyInput("");
  };

  const handlePostReply = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!activeSlug || !session || !replyingTo || replySubmitting) return;
    const trimmed = replyInput.trim();
    if (!trimmed) {
      setCommentError("Reply cannot be empty.");
      return;
    }
    if (trimmed.length > 1000) {
      setCommentError("Reply must be 1000 characters or fewer.");
      return;
    }
    setReplySubmitting(true);
    setCommentError(null);
    try {
      await postArticleComment(activeSlug, trimmed, replyingTo.targetId);
      setReplyingTo(null);
      setReplyInput("");
      const res = await fetchArticleComments(activeSlug, commentPage, 10);
      setComments(res.items);
      setCommentPage(res.page);
      setCommentTotalPages(res.totalPages);
      setCommentTotal(res.totalComments ?? res.totalElements);
      void fetchArticles();
    } catch (err) {
      setCommentError(formatCommentError(err, "Failed to post reply."));
    } finally {
      setReplySubmitting(false);
    }
  };

  const handleDeleteComment = async (commentId: number) => {
    if (!activeSlug || !session || deletingCommentId !== null) return;
    setDeletingCommentId(commentId);
    setCommentError(null);
    try {
      await deleteArticleComment(activeSlug, commentId);
      const nextPage = comments.length === 1 && commentPage > 0 ? commentPage - 1 : commentPage;
      const res = await fetchArticleComments(activeSlug, nextPage, 10);
      setComments(res.items);
      setCommentPage(res.page);
      setCommentTotalPages(res.totalPages);
      setCommentTotal(res.totalComments ?? res.totalElements);
      void fetchArticles();
    } catch (err) {
      setCommentError(formatCommentError(err, "Failed to delete comment."));
    } finally {
      setDeletingCommentId(null);
    }
  };

  const handleToggleBookmark = async () => {
    if (!article || session?.role !== "USER" || actionBusy) return;
    const next = !bookmarked;
    setBookmarked(next);
    setActionBusy(true);
    try {
      await recordUserEvent({
        articleId: article.id,
        eventType: next ? "BOOKMARK" : "UNBOOKMARK",
      });
    } catch {
      setBookmarked(!next);
    } finally {
      setActionBusy(false);
    }
  };

  const handleToggleLike = async () => {
    if (!article || session?.role !== "USER" || actionBusy) return;
    const next = !liked;
    setLiked(next);
    setActionBusy(true);
    try {
      await recordUserEvent({
        articleId: article.id,
        eventType: next ? "LIKE" : "UNLIKE",
      });
    } catch {
      setLiked(!next);
    } finally {
      setActionBusy(false);
    }
  };

  const [query, setQuery] = useState("");

  const handleCategoryChange = (category: CategoryFilter) => {
    navigate(category === "All" ? "/" : `/?category=${category}`);
  };

  const handleSelectFromSearch = (a: Article) => {
    setQuery("");
    navigate(`/articles/${a.slug ?? a.id}`);
  };
  if (loading) {
    return (
      <div data-state="loading" className="min-h-screen bg-[#F7F8FA] flex flex-col items-center justify-center">
        <img src={loadingGif} alt="Loading" className="h-16 w-16" />
        <p className="mt-3 font-mono text-sm text-slate-400">Loading...</p>
      </div>
    );
  }
  
  if (!article) {
    return (
      <div className="min-h-screen bg-[#F7F8FA]">
        <Header
          activeCategory="All"
          onCategoryChange={handleCategoryChange}
          query={query}
          onQueryChange={setQuery}
          articles={allArticles}
          onSelectArticle={handleSelectFromSearch}
        />
        <main data-state="not-found" className="mx-auto max-w-3xl px-4 py-20 text-center sm:px-6">
          <p className="font-mono text-xs uppercase tracking-widest text-slate-400">404</p>
          <h1 className="mt-2 font-display text-2xl font-bold text-[#0B0F1A]">
            We couldn't find that article.
          </h1>
          <p className="mt-2 text-sm text-slate-500">
            It may have been unpublished or the link is out of date.
          </p>
        </main>
        <Footer />
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-[#F7F8FA]">
      <Header
        activeCategory="All"
        onCategoryChange={handleCategoryChange}
        query={query}
        onQueryChange={setQuery}
        articles={allArticles}
        onSelectArticle={handleSelectFromSearch}
      />

      <main className="mx-auto max-w-3xl px-4 py-8 sm:px-6">
        <Link
          to="/"
          className="mb-6 inline-flex items-center gap-1.5 font-mono text-xs text-slate-400 transition-colors hover:text-[#3D5AFE]"
        >
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-3.5 w-3.5">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M15 19l-7-7 7-7" />
          </svg>
          All stories
        </Link>

        <div
          className={`mb-8 flex h-56 items-center justify-center rounded-lg bg-gradient-to-br bg-cover bg-center sm:h-72 ${CATEGORY_GRADIENT[primaryCategory(article.categories)]}`}
          style={safeImageUrl(article.imagePath) ? { backgroundImage: `url(${safeImageUrl(article.imagePath)})` } : undefined}
        >
          {!safeImageUrl(article.imagePath) && (
            <span className="font-display text-6xl font-bold text-white/20 select-none" aria-hidden="true">
              {article.index}
            </span>
          )}
        </div>

        <div className="mb-3 flex flex-wrap items-center gap-2">
          {displayCategories(article.categories).map((name) => (
            <Tag key={name} category={name} />
          ))}
        </div>

        <article ref={articleContentRef}>
        <h1 className="mb-4 font-display text-3xl font-bold leading-tight text-[#0B0F1A] sm:text-4xl">
          {article.title}
        </h1>

        <div className="mb-8 flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 pb-6 font-mono text-xs text-slate-400">
          <div className="flex flex-wrap items-center gap-3">
          {article.author && <span className="text-slate-600">{article.author}</span>}
          {article.author && <span aria-hidden="true">·</span>}
          <span>{article.date}</span>
          <span aria-hidden="true">·</span>
          <span>{article.readTime} read</span>
          <span aria-hidden="true">·</span>
          <span>{article.views} views</span>
          <span aria-hidden="true">·</span>
          <a href="#comments" className="transition-colors hover:text-slate-700">
            {commentTotal ?? article.commentCount ?? 0}{" "}
            {(commentTotal ?? article.commentCount ?? 0) === 1 ? "comment" : "comments"}
          </a>
          </div>

          {session?.role === "USER" && (
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => void handleToggleLike()}
                disabled={actionBusy}
                aria-pressed={liked}
                className={`cursor-pointer rounded-full border px-3 py-1 font-mono text-[11px] font-medium transition ${
                  liked
                    ? "border-[#FF6B35]/40 bg-[#FF6B35]/10 text-[#FF6B35]"
                    : "border-slate-200 bg-white text-slate-600 hover:border-slate-300"
                }`}
              >
                {liked ? "♥ Liked" : "♡ Like"}
              </button>
              <button
                type="button"
                onClick={() => void handleToggleBookmark()}
                disabled={actionBusy}
                aria-pressed={bookmarked}
                className={`cursor-pointer rounded-full px-3 py-1 font-mono text-[11px] font-medium transition ${
                  bookmarked
                    ? "nexora-btn"
                    : "nexora-border-pill text-slate-600"
                }`}
              >
                {bookmarked ? "★ Saved" : "☆ Save"}
              </button>
            </div>
          )}
        </div>

        <ArticleBody blocks={article.content} />
        </article>

        <FollowArticleCard />

        <section
          id="comments"
          aria-labelledby="comments-heading"
          className="mt-14 border-t border-slate-200 pt-10"
        >
          <div className="mb-6 flex items-baseline justify-between gap-4">
            <h2 id="comments-heading" className="font-serif text-2xl font-bold text-slate-900">
              Discussion
            </h2>
            <span className="font-mono text-xs text-slate-500">
              {commentTotal ?? article.commentCount ?? 0}{" "}
              {(commentTotal ?? article.commentCount ?? 0) === 1 ? "comment" : "comments"}
            </span>
          </div>

          {session ? (
            <form onSubmit={handlePostComment} className="mb-8 rounded-xl border border-slate-200 bg-slate-50/70 p-4">
              <label htmlFor="comment-body" className="mb-2 block font-mono text-xs text-slate-600">
                Commenting as{" "}
                <span className="font-semibold text-slate-900">
                  @{session.role === "ADMIN" ? "admin" : session.username}
                </span>
              </label>
              <textarea
                id="comment-body"
                rows={3}
                maxLength={1000}
                value={commentInput}
                onChange={(e) => setCommentInput(e.target.value)}
                placeholder="Share a thoughtful perspective on this article..."
                className="nexora-input w-full rounded-lg bg-white px-3.5 py-2.5 text-sm text-slate-900 placeholder:text-slate-400"
              />
              <div className="mt-3 flex flex-wrap items-center justify-between gap-3">
                <span className="font-mono text-[11px] text-slate-400">
                  {commentInput.trim().length}/1000
                </span>
                <button
                  type="submit"
                  disabled={commentSubmitting || commentInput.trim().length === 0}
                  className="nexora-btn cursor-pointer rounded-lg px-4 py-1.5 font-mono text-xs font-medium disabled:cursor-not-allowed disabled:opacity-50"
                >
                  {commentSubmitting ? "Posting..." : "Post comment"}
                </button>
              </div>
            </form>
          ) : (
            <div className="mb-8 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-slate-50/70 px-4 py-3.5">
              <p className="text-sm text-slate-600">
                Sign in to join the conversation and improve your personalized feed.
              </p>
              <Link
                to="/login"
                className="nexora-btn rounded-lg px-3.5 py-1.5 font-mono text-xs font-medium"
              >
                Sign in
              </Link>
            </div>
          )}

          {commentError && (
            <p className="mb-4 rounded-lg border border-rose-200 bg-rose-50 px-3.5 py-2 text-xs text-rose-700">
              {commentError}
            </p>
          )}

          {commentsLoading ? (
            <p className="py-6 font-mono text-xs text-slate-400">Loading comments...</p>
          ) : comments.length === 0 ? (
            <p className="py-6 text-sm text-slate-500">
              No comments yet. Be the first to share your thoughts.
            </p>
          ) : (
            <ul className="space-y-4">
              {comments.map((c) => {
                const renderItemHeader = (item: ArticleComment, rootId: number) => {
                  const canDelete =
                    session?.role === "ADMIN" ||
                    (session?.username &&
                      session.username.toLowerCase() === item.authorUsername.toLowerCase());
                  const isActiveReplyTarget = replyingTo?.targetId === item.id;

                  return (
                    <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
                      <div className="flex flex-wrap items-center gap-2 font-mono text-xs">
                        <span className="font-semibold text-slate-900">@{item.authorUsername}</span>
                        {item.authorRole === "ADMIN" && (
                          <span className="rounded bg-slate-900 px-1.5 py-0.5 text-[10px] font-medium text-white">
                            ADMIN
                          </span>
                        )}
                        {item.replyToUsername && (
                          <span className="text-[11px] text-indigo-600">
                            ↳ @{item.replyToUsername}
                          </span>
                        )}
                        <span className="text-slate-300" aria-hidden="true">
                          ·
                        </span>
                        <time dateTime={item.createdAt} className="text-slate-400">
                          {new Date(item.createdAt).toLocaleDateString(undefined, {
                            year: "numeric",
                            month: "short",
                            day: "numeric",
                          })}
                        </time>
                      </div>
                      <div className="flex items-center gap-3 font-mono text-[11px]">
                        {session && (
                          <button
                            type="button"
                            onClick={() => handleOpenReply(rootId, item.id, item.authorUsername)}
                            className={`cursor-pointer transition ${
                              isActiveReplyTarget
                                ? "font-semibold text-indigo-600"
                                : "text-slate-500 hover:text-indigo-600"
                            }`}
                          >
                            {isActiveReplyTarget ? "Cancel" : "Reply"}
                          </button>
                        )}
                        {canDelete && (
                          <button
                            type="button"
                            onClick={() => handleDeleteComment(item.id)}
                            disabled={deletingCommentId === item.id}
                            className="cursor-pointer text-slate-400 transition hover:text-rose-600 disabled:opacity-50"
                          >
                            {deletingCommentId === item.id ? "Deleting..." : "Delete"}
                          </button>
                        )}
                      </div>
                    </div>
                  );
                };

                const replies = c.replies ?? [];
                const isReplyingInThread = replyingTo?.rootId === c.id;

                return (
                  <li
                    key={c.id}
                    className="rounded-xl border border-slate-200/90 bg-white p-4 shadow-2xs"
                  >
                    {renderItemHeader(c, c.id)}
                    <p className="whitespace-pre-wrap break-words text-sm leading-relaxed text-slate-700">
                      {c.body}
                    </p>

                    {replies.length > 0 && (
                      <ul className="mt-3.5 space-y-2.5 border-l-2 border-slate-200 pl-3.5 sm:pl-4">
                        {replies.map((reply) => (
                          <li
                            key={reply.id}
                            className="rounded-lg border border-slate-200/70 bg-slate-50/70 p-3"
                          >
                            {renderItemHeader(reply, c.id)}
                            <p className="whitespace-pre-wrap break-words text-sm leading-relaxed text-slate-700">
                              {reply.body}
                            </p>
                          </li>
                        ))}
                      </ul>
                    )}

                    {isReplyingInThread && replyingTo && (
                      <form
                        onSubmit={handlePostReply}
                        className="mt-3.5 rounded-lg border border-indigo-200/80 bg-slate-50/80 p-3"
                      >
                        <div className="mb-2 flex items-center justify-between gap-2 font-mono text-[11px] text-slate-600">
                          <span>
                            Replying to <span className="font-semibold text-slate-900">@{replyingTo.username}</span>
                          </span>
                          <button
                            type="button"
                            onClick={() => {
                              setReplyingTo(null);
                              setReplyInput("");
                            }}
                            className="cursor-pointer text-slate-400 transition hover:text-slate-700"
                          >
                            Close
                          </button>
                        </div>
                        <textarea
                          rows={2}
                          maxLength={1000}
                          autoFocus
                          value={replyInput}
                          onChange={(e) => setReplyInput(e.target.value)}
                          placeholder={`Reply to @${replyingTo.username}...`}
                          className="nexora-input w-full rounded-lg bg-white px-3 py-2 text-sm text-slate-900 placeholder:text-slate-400"
                        />
                        <div className="mt-2 flex items-center justify-between gap-3">
                          <span className="font-mono text-[11px] text-slate-400">
                            {replyInput.trim().length}/1000
                          </span>
                          <button
                            type="submit"
                            disabled={replySubmitting || replyInput.trim().length === 0}
                            className="nexora-btn cursor-pointer rounded-lg px-3.5 py-1 font-mono text-xs font-medium disabled:cursor-not-allowed disabled:opacity-50"
                          >
                            {replySubmitting ? "Replying..." : "Reply"}
                          </button>
                        </div>
                      </form>
                    )}
                  </li>
                );
              })}
            </ul>
          )}

          {commentTotalPages > 1 && (
            <div className="mt-6 flex items-center justify-between border-t border-slate-100 pt-4 font-mono text-xs text-slate-500">
              <button
                type="button"
                disabled={commentPage <= 0 || commentsLoading}
                onClick={() => loadCommentsPage(commentPage - 1)}
                className="rounded border border-slate-200 px-3 py-1 transition hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-40"
              >
                Previous
              </button>
              <span>
                Page {commentPage + 1} of {commentTotalPages}
              </span>
              <button
                type="button"
                disabled={commentPage + 1 >= commentTotalPages || commentsLoading}
                onClick={() => loadCommentsPage(commentPage + 1)}
                className="rounded border border-slate-200 px-3 py-1 transition hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-40"
              >
                Next
              </button>
            </div>
          )}
        </section>
        <HighlightAskPill containerRef={articleContentRef} />
      </main>

      <Footer />
    </div>
  );
}
