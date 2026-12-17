import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import Tag from "./Tag";
import { displayCategories } from "../lib/categoryStyles";
import { fetchArticles } from "../lib/store";
import {
  deleteArticleComment,
  fetchLikedArticles,
  fetchUserComments,
  recordUserEvent,
} from "../lib/userApi";
import type { LikedArticle, UserCommentActivity } from "../types";

export default function SettingsActivitySection() {
  const [tab, setTab] = useState<"likes" | "comments">("likes");
  const [likes, setLikes] = useState<LikedArticle[]>([]);
  const [comments, setComments] = useState<UserCommentActivity[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<number | null>(null);

  const loadActivity = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [likesRes, commentsRes] = await Promise.all([
        fetchLikedArticles(0, 30),
        fetchUserComments(0, 30),
      ]);
      setLikes(likesRes.items);
      setComments(commentsRes.items);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not load your activity.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadActivity();
  }, [loadActivity]);

  const handleUnlike = async (articleId: number) => {
    if (busyId !== null) return;
    const prev = likes;
    setLikes((list) => list.filter((item) => item.id !== articleId));
    setBusyId(articleId);
    try {
      await recordUserEvent({ articleId, eventType: "UNLIKE" });
    } catch {
      setLikes(prev);
      setError("Could not update like status.");
    } finally {
      setBusyId(null);
    }
  };

  const handleDeleteComment = async (comment: UserCommentActivity) => {
    if (busyId !== null) return;
    const prev = comments;
    setComments((list) => list.filter((item) => item.id !== comment.id));
    setBusyId(comment.id);
    try {
      await deleteArticleComment(comment.articleSlug, comment.id);
      void fetchArticles();
    } catch {
      setComments(prev);
      setError("Could not delete comment.");
    } finally {
      setBusyId(null);
    }
  };

  return (
    <div className="rounded-xl border border-slate-200 bg-white shadow-sm">
      <div className="flex gap-6 border-b border-slate-200 px-6 pt-4">
        <button
          type="button"
          onClick={() => setTab("likes")}
          className={`cursor-pointer border-b-2 pb-3 font-mono text-xs font-semibold uppercase tracking-wider transition ${
            tab === "likes"
              ? "nexora-tab-active text-[#0B0F1A]"
              : "border-transparent text-slate-400 hover:text-slate-700"
          }`}
        >
          Liked Stories ({likes.length})
        </button>
        <button
          type="button"
          onClick={() => setTab("comments")}
          className={`cursor-pointer border-b-2 pb-3 font-mono text-xs font-semibold uppercase tracking-wider transition ${
            tab === "comments"
              ? "nexora-tab-active text-[#0B0F1A]"
              : "border-transparent text-slate-400 hover:text-slate-700"
          }`}
        >
          Posted Comments ({comments.length})
        </button>
      </div>

      <div className="p-6">
        {error && (
          <div className="mb-4 rounded-md bg-red-50 px-4 py-2.5 text-xs text-red-700 ring-1 ring-red-200">
            {error}
          </div>
        )}

        {loading ? (
          <p className="py-6 text-center font-mono text-xs text-slate-400">
            Loading your activity…
          </p>
        ) : tab === "likes" ? (
          likes.length === 0 ? (
            <div className="py-6 text-center">
              <p className="font-display text-sm font-semibold text-[#0B0F1A]">
                No liked stories yet
              </p>
              <p className="mt-1 text-xs text-slate-500">
                Tap Like on articles you enjoy and they will appear here.
              </p>
            </div>
          ) : (
            <ul className="divide-y divide-slate-100">
              {likes.map((item) => (
                <li
                  key={item.id}
                  className="flex flex-col justify-between gap-3 py-3.5 first:pt-0 last:pb-0 sm:flex-row sm:items-center"
                >
                  <div className="min-w-0 flex-1">
                    <div className="mb-1 flex flex-wrap items-center gap-1.5">
                      {displayCategories(item.categories)
                        .slice(0, 2)
                        .map((cat) => (
                          <Tag key={cat} category={cat} />
                        ))}
                      {item.likedAt && (
                        <span className="font-mono text-[11px] text-slate-400">
                          Liked {new Date(item.likedAt).toLocaleDateString()}
                        </span>
                      )}
                    </div>
                    <Link
                      to={`/articles/${item.slug}`}
                      className="block font-display text-sm font-semibold text-[#0B0F1A] transition-colors hover:text-[#3D5AFE]"
                    >
                      {item.title}
                    </Link>
                    <p className="mt-0.5 font-mono text-[11px] text-slate-400">
                      {item.views} views · {item.commentCount ?? 0}{" "}
                      {(item.commentCount ?? 0) === 1 ? "comment" : "comments"}
                    </p>
                  </div>

                  <button
                    type="button"
                    disabled={busyId === item.id}
                    onClick={() => void handleUnlike(item.id)}
                    className="nexora-border-pill shrink-0 self-start rounded-full px-3 py-1 font-mono text-[11px] font-medium text-slate-600 disabled:opacity-50 sm:self-center"
                  >
                    Unlike
                  </button>
                </li>
              ))}
            </ul>
          )
        ) : comments.length === 0 ? (
          <div className="py-6 text-center">
            <p className="font-display text-sm font-semibold text-[#0B0F1A]">
              No comments posted yet
            </p>
            <p className="mt-1 text-xs text-slate-500">
              Join a discussion on any article to manage your responses here.
            </p>
          </div>
        ) : (
          <ul className="divide-y divide-slate-100">
            {comments.map((comment) => (
              <li
                key={comment.id}
                className="flex flex-col justify-between gap-3 py-3.5 first:pt-0 last:pb-0 sm:flex-row sm:items-start"
              >
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center gap-2 font-mono text-[11px] text-slate-400">
                    <Link
                      to={`/articles/${comment.articleSlug}#comments`}
                      className="font-semibold text-[#0B0F1A] hover:underline"
                    >
                      {comment.articleTitle}
                    </Link>
                    <span aria-hidden="true">·</span>
                    <time dateTime={comment.createdAt}>
                      {new Date(comment.createdAt).toLocaleDateString()}
                    </time>
                  </div>
                  <p className="mt-1.5 whitespace-pre-wrap break-words text-sm text-slate-700">
                    {comment.body}
                  </p>
                </div>

                <button
                  type="button"
                  disabled={busyId === comment.id}
                  onClick={() => void handleDeleteComment(comment)}
                  className="shrink-0 cursor-pointer self-start rounded-full border border-rose-200 bg-rose-50 px-3 py-1 font-mono text-[11px] font-medium text-rose-600 transition hover:bg-rose-100 disabled:opacity-50"
                >
                  {busyId === comment.id ? "Deleting…" : "Delete"}
                </button>
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}
