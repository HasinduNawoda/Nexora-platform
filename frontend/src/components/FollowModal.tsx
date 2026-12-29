import { useEffect, useState } from "react";
import { AnimatePresence, motion } from "framer-motion";
import { refreshAuthSession, useAuthSession } from "../lib/auth";
import { subscribeToNewsletter } from "../lib/newsletterApi";
import { useNewsletter } from "../lib/useNewsletter";

function MailWatermark() {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 120 120"
      fill="none"
      className="pointer-events-none absolute -top-5 -right-5 h-32 w-32 select-none text-[#3D5AFE]/[0.15]"
    >
      <rect
        x="10"
        y="24"
        width="100"
        height="72"
        rx="14"
        stroke="currentColor"
        strokeWidth="6.5"
      />
      <path
        d="M16 34L60 66L104 34"
        stroke="currentColor"
        strokeWidth="6.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <circle cx="94" cy="24" r="7" fill="currentColor" />
    </svg>
  );
}

function extractSubscribeError(err: unknown): string {
  if (err instanceof Error && err.message) {
    try {
      const parsed = JSON.parse(err.message) as Record<string, string>;
      return parsed.error || parsed.email || parsed.message || Object.values(parsed)[0] || "Could not subscribe.";
    } catch {
      return err.message;
    }
  }
  return "Could not subscribe right now. Please try again.";
}

const NEXORA_GLASS_CARD_CLASS =
  "relative overflow-hidden rounded-2xl border border-white/50 bg-gradient-to-br from-white/10 via-white/[0.03] to-white/[0.07] text-[#0B0F1A] shadow-[0_24px_60px_-14px_rgba(61,90,254,0.28),0_10px_28px_-10px_rgba(124,58,237,0.18),inset_0_1.5px_0_rgba(255,255,255,0.75),inset_1px_0_0_rgba(255,255,255,0.4),inset_0_-1px_0_rgba(124,58,237,0.14)] ring-1 ring-[#3D5AFE]/25 backdrop-blur-md backdrop-saturate-[180%]";

function GlassLayers() {
  return (
    <>
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 bg-gradient-to-br from-[#00A8FF]/[0.16] via-[#3D5AFE]/[0.11] to-[#7C3AED]/[0.18]"
      />
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 bg-gradient-to-tr from-transparent via-white/[0.02] to-white/10"
      />
      <MailWatermark />
    </>
  );
}

export function FollowArticleCard() {
  const { session } = useAuthSession();
  const { isFollowed, markFollowed } = useNewsletter();

  const [email, setEmail] = useState(() => session?.email ?? "");
  const [website, setWebsite] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (session?.email && !email) {
      setEmail(session.email);
    }
  }, [session?.email, email]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setMessage(null);
    const trimmed = email.trim();
    if (!trimmed) {
      setError("Please enter your email address.");
      return;
    }

    setSubmitting(true);
    try {
      const res = await subscribeToNewsletter(trimmed, website);
      markFollowed();
      if (session?.role === "USER") {
        void refreshAuthSession(true);
      }
      setMessage(res.message || "You're subscribed to Nexora daily updates.");
    } catch (err) {
      setError(extractSubscribeError(err));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <section aria-labelledby="article-follow-heading" className="mt-10">
      <div className={`${NEXORA_GLASS_CARD_CLASS} p-6`}>
        <GlassLayers />
        <div className="relative z-10">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div className="max-w-lg">
              <p className="font-mono text-[11px] font-semibold uppercase tracking-widest text-[#3D5AFE]">
                Daily Gmail Digest
              </p>
              <h2
                id="article-follow-heading"
                className="mt-1 font-display text-lg font-bold tracking-tight text-[#0B0F1A]"
              >
                Follow Nexora for daily AI &amp; tech signal
              </h2>
              <p className="mt-1 text-[13.5px] leading-relaxed text-slate-900/80">
                Get our top stories delivered straight to your Gmail—curated highlights, no spam.
              </p>
            </div>
          </div>

          {isFollowed || message ? (
            <div className="mt-4 inline-flex items-center gap-2 rounded-xl border border-white/55 bg-white/30 px-4 py-2.5 text-[13px] font-medium text-[#0B0F1A] shadow-[inset_0_1px_0_rgba(255,255,255,0.65)] backdrop-blur-sm">
              <span className="inline-flex h-5 w-5 items-center justify-center rounded-full bg-[#0B0F1A]/90 text-[11px] text-white">
                ✓
              </span>
              <span>{message ?? "You're following Nexora daily updates."}</span>
            </div>
          ) : (
            <form onSubmit={handleSubmit} noValidate className="mt-4 flex flex-col gap-2.5 sm:flex-row">
              <div
                aria-hidden="true"
                className="pointer-events-none fixed -left-[9999px] -top-[9999px] h-0 w-0 overflow-hidden opacity-0"
              >
                <label htmlFor="article-follow-website">Website</label>
                <input
                  id="article-follow-website"
                  name="website"
                  type="text"
                  tabIndex={-1}
                  autoComplete="off"
                  value={website}
                  onChange={(e) => setWebsite(e.target.value)}
                />
              </div>

              <input
                type="email"
                autoComplete="email"
                maxLength={120}
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="Enter your email address..."
                aria-label="Email address"
                required
                className="min-w-0 flex-1 rounded-xl border border-white/60 bg-white/40 px-4 py-2.5 text-sm text-[#0B0F1A] placeholder:text-slate-600 shadow-[inset_0_1px_0_rgba(255,255,255,0.65)] outline-none backdrop-blur-sm transition focus:border-[#3D5AFE]/60 focus:ring-2 focus:ring-[#3D5AFE]/25"
              />
              <button
                type="submit"
                disabled={submitting}
                className="cursor-pointer rounded-xl bg-[#0B0F1A]/90 px-5 py-2.5 text-[13.5px] font-semibold text-white shadow-sm backdrop-blur-md transition-all hover:bg-[#0B0F1A] active:scale-[0.98] disabled:cursor-not-allowed disabled:opacity-60"
              >
                {submitting ? "Following…" : "Follow"}
              </button>
            </form>
          )}

          {error && (
            <div className="mt-3 rounded-xl border border-rose-300/60 bg-rose-500/12 px-3.5 py-2 text-xs font-medium text-rose-900 backdrop-blur-sm">
              {error}
            </div>
          )}
        </div>
      </div>
    </section>
  );
}

export default function FollowModal() {
  const { session } = useAuthSession();
  const { isModalOpen, closeFollowModal, markFollowed } = useNewsletter();

  const [email, setEmail] = useState(() => session?.email ?? "");
  const [website, setWebsite] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (isModalOpen) {
      setError(null);
      setSuccessMsg(null);
      if (session?.email && !email) {
        setEmail(session.email);
      }
    }
  }, [isModalOpen, session?.email, email]);

  useEffect(() => {
    if (!isModalOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") closeFollowModal(true);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [isModalOpen, closeFollowModal]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccessMsg(null);

    const trimmed = email.trim();
    if (!trimmed) {
      setError("Please enter your email address.");
      return;
    }

    setSubmitting(true);
    try {
      const res = await subscribeToNewsletter(trimmed, website);
      markFollowed();
      if (session?.role === "USER") {
        void refreshAuthSession(true);
      }
      setSuccessMsg(res.message || "You're subscribed to Nexora daily updates.");
    } catch (err) {
      setError(extractSubscribeError(err));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <AnimatePresence>
      {isModalOpen && (
        <motion.div
          key="nexora-follow-backdrop"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2 }}
          onClick={() => closeFollowModal(true)}
          className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/25 p-4 backdrop-blur-[2px]"
        >
          <motion.div
            role="dialog"
            aria-modal="true"
            aria-labelledby="nexora-follow-title"
            initial={{ opacity: 0, y: 16, scale: 0.96 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: 12, scale: 0.96 }}
            transition={{ duration: 0.22, ease: "easeOut" }}
            onClick={(e) => e.stopPropagation()}
            className="w-full max-w-[540px]"
          >
            <div className={`${NEXORA_GLASS_CARD_CLASS} p-6 sm:p-7`}>
              <GlassLayers />

              <div className="relative z-10">
                <div className="flex items-start justify-between gap-4">
                  <div>
                    <p className="font-mono text-[11px] font-semibold uppercase tracking-widest text-[#3D5AFE]">
                      Daily Gmail Digest
                    </p>
                    <h2
                      id="nexora-follow-title"
                      className="mt-1 font-display text-[19px] font-bold tracking-tight text-[#0B0F1A]"
                    >
                      Follow Nexora updates
                    </h2>
                  </div>
                  <button
                    type="button"
                    onClick={() => closeFollowModal(true)}
                    aria-label="Close follow dialog"
                    className="cursor-pointer rounded-xl p-1.5 text-[#0B0F1A]/75 transition-colors hover:bg-white/45 hover:text-[#0B0F1A]"
                  >
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={2} className="h-4 w-4">
                      <path strokeLinecap="round" strokeLinejoin="round" d="M6 18L18 6M6 6l12 12" />
                    </svg>
                  </button>
                </div>

                <p className="mt-2 text-[13.5px] leading-relaxed text-slate-900/85">
                  Receive our latest AI, cybersecurity, and software articles in one concise daily email via Gmail.
                </p>

                {successMsg ? (
                  <div className="mt-5 space-y-4">
                    <div className="rounded-xl border border-white/55 bg-white/35 px-4 py-3 text-[13.5px] font-medium text-[#0B0F1A] shadow-[inset_0_1px_0_rgba(255,255,255,0.7)] backdrop-blur-sm">
                      ✓ {successMsg}
                    </div>
                    <div className="flex justify-end">
                      <button
                        type="button"
                        onClick={() => closeFollowModal(true)}
                        className="cursor-pointer rounded-xl bg-[#0B0F1A]/90 px-4.5 py-2 text-[13px] font-semibold text-white shadow-sm backdrop-blur-md transition-all hover:bg-[#0B0F1A]"
                      >
                        Done
                      </button>
                    </div>
                  </div>
                ) : (
                  <form onSubmit={handleSubmit} noValidate className="mt-4 space-y-3">
                    <div
                      aria-hidden="true"
                      className="pointer-events-none fixed -left-[9999px] -top-[9999px] h-0 w-0 overflow-hidden opacity-0"
                    >
                      <label htmlFor="modal-follow-website">Website</label>
                      <input
                        id="modal-follow-website"
                        name="website"
                        type="text"
                        tabIndex={-1}
                        autoComplete="off"
                        value={website}
                        onChange={(e) => setWebsite(e.target.value)}
                      />
                    </div>

                    <input
                      type="email"
                      autoComplete="email"
                      maxLength={120}
                      value={email}
                      onChange={(e) => setEmail(e.target.value)}
                      placeholder="you@example.com"
                      aria-label="Email address"
                      required
                      className="w-full rounded-xl border border-white/60 bg-white/45 px-4 py-2.5 text-sm text-[#0B0F1A] placeholder:text-slate-600 shadow-[inset_0_1px_0_rgba(255,255,255,0.7)] outline-none backdrop-blur-sm transition focus:border-[#3D5AFE]/60 focus:ring-2 focus:ring-[#3D5AFE]/25"
                    />

                    {error && (
                      <div className="rounded-xl border border-rose-300/60 bg-rose-500/12 px-3.5 py-2 text-xs font-medium text-rose-900 backdrop-blur-sm">
                        {error}
                      </div>
                    )}

                    <div className="flex items-center justify-between gap-3 pt-1">
                      <button
                        type="button"
                        onClick={() => closeFollowModal(true)}
                        className="cursor-pointer rounded-xl px-3.5 py-2 text-[13px] font-medium text-[#0B0F1A]/80 transition-colors hover:bg-white/45 hover:text-[#0B0F1A]"
                      >
                        Maybe later
                      </button>
                      <button
                        type="submit"
                        disabled={submitting}
                        className="cursor-pointer rounded-xl bg-[#0B0F1A]/90 px-5 py-2 text-[13px] font-semibold text-white shadow-sm backdrop-blur-md transition-all hover:bg-[#0B0F1A] active:scale-[0.98] disabled:cursor-not-allowed disabled:opacity-60"
                      >
                        {submitting ? "Following…" : "Follow"}
                      </button>
                    </div>
                  </form>
                )}
              </div>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  );
}
