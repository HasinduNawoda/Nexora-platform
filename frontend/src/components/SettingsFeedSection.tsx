import { useEffect, useState } from "react";
import { refreshAuthSession } from "../lib/auth";
import {
  fetchUserNewsletterStatus,
  updateUserNewsletterPreference,
} from "../lib/newsletterApi";
import { useNewsletter } from "../lib/useNewsletter";
import { setLocalReaderSettings } from "../lib/readerSettings";
import {
  fetchFeedSettings,
  resetDismissedStories,
  updateFeedSettings,
} from "../lib/userApi";
import type { ReadingFontSize } from "../types";

const FONT_SIZE_OPTIONS: {
  value: ReadingFontSize;
  label: string;
  desc: string;
  sampleClass: string;
}[] = [
  {
    value: "COMPACT",
    label: "Compact",
    desc: "Tighter text for scanning more on screen.",
    sampleClass: "text-sm leading-snug",
  },
  {
    value: "STANDARD",
    label: "Standard",
    desc: "Balanced editorial spacing (default).",
    sampleClass: "text-sm sm:text-base leading-relaxed",
  },
  {
    value: "LARGE",
    label: "Large",
    desc: "Generous size and line height for long deep dives.",
    sampleClass: "text-base sm:text-lg leading-relaxed",
  },
];

export default function SettingsFeedSection() {
  const [emaWidgetEnabled, setEmaWidgetEnabled] = useState(true);
  const [highlightAskEnabled, setHighlightAskEnabled] = useState(true);
  const [readingFontSize, setReadingFontSize] = useState<ReadingFontSize>("STANDARD");
  const [dismissedCount, setDismissedCount] = useState(0);
  const [newsletterSubscribed, setNewsletterSubscribed] = useState(false);
  const [newsletterHasEmail, setNewsletterHasEmail] = useState(false);
  const [newsletterBusy, setNewsletterBusy] = useState(false);
  const { markFollowed, markUnfollowed } = useNewsletter();

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [resetting, setResetting] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchFeedSettings()
      .then((res) => {
        setEmaWidgetEnabled(res.emaWidgetEnabled);
        setHighlightAskEnabled(res.highlightAskEnabled);
        setReadingFontSize(res.readingFontSize);
        setDismissedCount(res.dismissedCount);
        setLocalReaderSettings({
          emaWidgetEnabled: res.emaWidgetEnabled,
          highlightAskEnabled: res.highlightAskEnabled,
          readingFontSize: res.readingFontSize,
        });
      })
      .catch((err) => {
        setError(err instanceof Error ? err.message : "Could not load feed settings.");
      })
      .finally(() => setLoading(false));

    fetchUserNewsletterStatus()
      .then((res) => {
        setNewsletterSubscribed(res.subscribed);
        setNewsletterHasEmail(res.hasEmail);
      })
      .catch(() => {});
  }, []);

  const persistSettings = async (
    nextEma: boolean,
    nextHighlight: boolean,
    nextFont: ReadingFontSize
  ) => {
    const prev = { emaWidgetEnabled, highlightAskEnabled, readingFontSize };
    setEmaWidgetEnabled(nextEma);
    setHighlightAskEnabled(nextHighlight);
    setReadingFontSize(nextFont);
    setLocalReaderSettings({
      emaWidgetEnabled: nextEma,
      highlightAskEnabled: nextHighlight,
      readingFontSize: nextFont,
    });

    setSaving(true);
    setMessage(null);
    setError(null);
    try {
      const updated = await updateFeedSettings({
        emaWidgetEnabled: nextEma,
        highlightAskEnabled: nextHighlight,
        readingFontSize: nextFont,
      });
      setEmaWidgetEnabled(updated.emaWidgetEnabled);
      setHighlightAskEnabled(updated.highlightAskEnabled);
      setReadingFontSize(updated.readingFontSize);
      setDismissedCount(updated.dismissedCount);
      setMessage("Feed & reading settings updated.");
    } catch (err) {
      setEmaWidgetEnabled(prev.emaWidgetEnabled);
      setHighlightAskEnabled(prev.highlightAskEnabled);
      setReadingFontSize(prev.readingFontSize);
      setLocalReaderSettings(prev);
      setError(err instanceof Error ? err.message : "Could not save feed settings.");
    } finally {
      setSaving(false);
    }
  };

  const handleToggleNewsletter = async () => {
    if (newsletterBusy) return;
    const next = !newsletterSubscribed;
    setNewsletterBusy(true);
    setMessage(null);
    setError(null);
    try {
      const updated = await updateUserNewsletterPreference(next);
      setNewsletterSubscribed(updated.subscribed);
      setNewsletterHasEmail(updated.hasEmail);
      if (updated.subscribed) {
        markFollowed();
      } else {
        markUnfollowed();
      }
      void refreshAuthSession(true);
      setMessage(
        updated.subscribed
          ? "Daily Gmail news updates enabled."
          : "Daily Gmail news updates turned off."
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not update email subscription.");
    } finally {
      setNewsletterBusy(false);
    }
  };

  const handleResetDismissed = async () => {
    if (resetting || dismissedCount === 0) return;
    setResetting(true);
    setMessage(null);
    setError(null);
    try {
      const res = await resetDismissedStories();
      setDismissedCount(0);
      setMessage(
        res.cleared === 0
          ? "No hidden stories found."
          : `Restored ${res.cleared} hidden ${res.cleared === 1 ? "story" : "stories"} to your feed.`
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : "Could not restore hidden stories.");
    } finally {
      setResetting(false);
    }
  };

  if (loading) {
    return (
      <div className="rounded-xl border border-slate-200 bg-white p-8 text-center font-mono text-xs text-slate-400">
        Loading feed &amp; reading settings…
      </div>
    );
  }

  return (
    <div className="space-y-6">
      {/* Ema Assistant Controls */}
      <div className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <h3 className="font-display text-base font-semibold text-[#0B0F1A]">Ema AI Assistant</h3>
        <p className="mt-1 text-sm text-slate-500">
          Control how Ema appears across Nexora while browsing and reading articles.
        </p>

        <div className="mt-5 divide-y divide-slate-100">
          <div className="flex items-center justify-between gap-4 pb-4">
            <div>
              <p className="font-display text-sm font-semibold text-[#0B0F1A]">
                Show floating Ema assistant button
              </p>
              <p className="text-xs text-slate-500">
                Turn off for a distraction-free reading layout across articles and feeds.
              </p>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={emaWidgetEnabled}
              disabled={saving}
              onClick={() =>
                void persistSettings(!emaWidgetEnabled, highlightAskEnabled, readingFontSize)
              }
              className={`relative inline-flex h-6 w-11 shrink-0 cursor-pointer items-center rounded-full transition-colors disabled:opacity-60 ${
                emaWidgetEnabled ? "nexora-btn" : "bg-slate-200"
              }`}
            >
              <span
                className={`inline-block h-4 w-4 transform rounded-full bg-white shadow transition-transform ${
                  emaWidgetEnabled ? "translate-x-6" : "translate-x-1"
                }`}
              />
            </button>
          </div>

          <div className="flex items-center justify-between gap-4 pt-4">
            <div>
              <p className="font-display text-sm font-semibold text-[#0B0F1A]">
                Highlight text to Ask Ema
              </p>
              <p className="text-xs text-slate-500">
                Show the quick &ldquo;Ask Ema&rdquo; pill whenever you highlight a passage in an article.
              </p>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={highlightAskEnabled && emaWidgetEnabled}
              disabled={saving || !emaWidgetEnabled}
              onClick={() =>
                void persistSettings(emaWidgetEnabled, !highlightAskEnabled, readingFontSize)
              }
              className={`relative inline-flex h-6 w-11 shrink-0 cursor-pointer items-center rounded-full transition-colors disabled:cursor-not-allowed disabled:opacity-50 ${
                highlightAskEnabled && emaWidgetEnabled ? "nexora-btn" : "bg-slate-200"
              }`}
            >
              <span
                className={`inline-block h-4 w-4 transform rounded-full bg-white shadow transition-transform ${
                  highlightAskEnabled && emaWidgetEnabled ? "translate-x-6" : "translate-x-1"
                }`}
              />
            </button>
          </div>

          <div className="flex items-center justify-between gap-4 border-t border-slate-100 pt-4">
            <div>
              <p className="font-display text-sm font-semibold text-[#0B0F1A]">
                Daily Gmail news updates
              </p>
              <p className="mt-0.5 text-xs text-slate-500">
                {newsletterHasEmail
                  ? "Receive Nexora's curated daily article digest in your Gmail inbox."
                  : "Add an email address in the Profile section above to enable email digests."}
              </p>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={newsletterSubscribed}
              disabled={newsletterBusy || (!newsletterHasEmail && !newsletterSubscribed)}
              onClick={() => void handleToggleNewsletter()}
              className={`relative inline-flex h-6 w-11 shrink-0 cursor-pointer items-center rounded-full transition-colors disabled:cursor-not-allowed disabled:opacity-50 ${
                newsletterSubscribed ? "nexora-btn" : "bg-slate-200"
              }`}
            >
              <span
                className={`inline-block h-4 w-4 transform rounded-full bg-white shadow transition-transform ${
                  newsletterSubscribed ? "translate-x-6" : "translate-x-1"
                }`}
              />
            </button>
          </div>
        </div>
      </div>

      {/* Article Typography */}
      <div className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <h3 className="font-display text-base font-semibold text-[#0B0F1A]">
          Article reading text size
        </h3>
        <p className="mt-1 text-sm text-slate-500">
          Applies immediately whenever you open an article on Nexora.
        </p>

        <div className="mt-4 grid gap-3 sm:grid-cols-3">
          {FONT_SIZE_OPTIONS.map((opt) => {
            const active = readingFontSize === opt.value;
            return (
              <button
                key={opt.value}
                type="button"
                disabled={saving}
                onClick={() =>
                  void persistSettings(emaWidgetEnabled, highlightAskEnabled, opt.value)
                }
                className={`cursor-pointer rounded-lg border p-3.5 text-left transition disabled:opacity-60 ${
                  active ? "nexora-border-card-tinted" : "border-slate-200 hover:border-slate-300"
                }`}
              >
                <p className="font-display text-sm font-semibold text-[#0B0F1A]">{opt.label}</p>
                <p className="mt-1 text-xs text-slate-500">{opt.desc}</p>
              </button>
            );
          })}
        </div>

        <div className="mt-4 rounded-lg border border-slate-100 bg-slate-50/70 px-4 py-3">
          <p className="mb-1 font-mono text-[10px] uppercase tracking-wider text-slate-400">
            Preview
          </p>
          <p
            className={`text-slate-700 ${
              FONT_SIZE_OPTIONS.find((o) => o.value === readingFontSize)?.sampleClass ??
              "text-sm sm:text-base leading-relaxed"
            }`}
          >
            Two-stage vector retrieval pairs semantic similarity with your reading depth for sharper daily stories.
          </p>
        </div>
      </div>

      {/* Hidden Stories Reset */}
      <div className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div>
            <h3 className="font-display text-base font-semibold text-[#0B0F1A]">
              Hidden &ldquo;Not interested&rdquo; stories
            </h3>
            <p className="mt-1 text-sm text-slate-500">
              {dismissedCount === 0
                ? "You have no hidden stories right now."
                : `${dismissedCount} ${dismissedCount === 1 ? "story is" : "stories are"} currently hidden from your For You feed.`}
            </p>
          </div>
          <button
            type="button"
            disabled={resetting || dismissedCount === 0}
            onClick={() => void handleResetDismissed()}
            className="nexora-border-pill cursor-pointer rounded-md px-4 py-2 font-mono text-xs font-medium text-[#0B0F1A] disabled:cursor-not-allowed disabled:opacity-45"
          >
            {resetting ? "Restoring…" : "Restore hidden stories"}
          </button>
        </div>
      </div>

      {error && (
        <div className="rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 ring-1 ring-red-200">
          {error}
        </div>
      )}

      {message && (
        <div className="rounded-md bg-emerald-50 px-4 py-3 text-sm text-emerald-700 ring-1 ring-emerald-200">
          {message}
        </div>
      )}
    </div>
  );
}
