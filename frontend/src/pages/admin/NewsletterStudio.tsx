import { useCallback, useEffect, useMemo, useState } from "react";
import AdminLayout from "../../components/admin/AdminLayout";
import GmailConnectionPanel from "../../components/admin/GmailConnectionPanel";
import { useGmailStatus } from "../../lib/newsFeed";
import {
  deleteAdminNewsletterSubscriber,
  fetchAdminNewsletterDashboard,
  fetchAdminNewsletterSubscribers,
  sendAdminNewsletterDigest,
  updateAdminNewsletterSettings,
} from "../../lib/newsletterApi";
import type {
  DigestArticleItem,
  NewsletterDashboard,
  NewsletterSubscribersPage,
} from "../../types";

const TIMEZONES = [
  "Asia/Colombo",
  "UTC",
  "America/New_York",
  "America/Los_Angeles",
  "Europe/London",
  "Asia/Singapore",
];

function extractApiError(err: unknown, fallback: string): string {
  if (err instanceof Error && err.message) {
    try {
      const parsed = JSON.parse(err.message) as Record<string, string>;
      return parsed.error || parsed.message || Object.values(parsed)[0] || fallback;
    } catch {
      return err.message;
    }
  }
  return fallback;
}

function safeImageSrc(raw?: string | null): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (trimmed.startsWith("/") && !trimmed.startsWith("//")) return trimmed;
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === "https:" ? trimmed : null;
  } catch {
    return null;
  }
}

export default function NewsletterStudio() {
  const { status: liveGmail } = useGmailStatus();
  const [activeTab, setActiveTab] = useState<"composer" | "followers">("composer");
  const [dashboard, setDashboard] = useState<NewsletterDashboard | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [subscribersPage, setSubscribersPage] = useState<NewsletterSubscribersPage | null>(null);
  const [subscribersLoading, setSubscribersLoading] = useState(false);
  const [subQuery, setSubQuery] = useState("");
  const [debouncedSubQuery, setDebouncedSubQuery] = useState("");
  const [subPageIndex, setSubPageIndex] = useState(0);
  const [removingSubId, setRemovingSubId] = useState<number | null>(null);

  const [selectedArticles, setSelectedArticles] = useState<DigestArticleItem[]>([]);
  const [subject, setSubject] = useState("");
  const [leadSummary, setLeadSummary] = useState("");

  const [autoEnabled, setAutoEnabled] = useState(false);
  const [autoHour, setAutoHour] = useState(20);
  const [autoMinute, setAutoMinute] = useState(0);
  const [autoTimezone, setAutoTimezone] = useState("Asia/Colombo");
  const [savingSettings, setSavingSettings] = useState(false);
  const [sending, setSending] = useState(false);
  const [showArchivePicker, setShowArchivePicker] = useState(false);

  const loadDashboard = useCallback(async (preserveSelection = false) => {
    try {
      const data = await fetchAdminNewsletterDashboard();
      setDashboard(data);
      setAutoEnabled(data.settings.autoSendEnabled);
      setAutoHour(data.settings.autoSendHour);
      setAutoMinute(data.settings.autoSendMinute);
      setAutoTimezone(data.settings.autoSendTimezone || "Asia/Colombo");
      if (!preserveSelection) {
        setSelectedArticles(data.queuedArticles);
        setSubject(data.defaultSubject);
      }
      setError(null);
    } catch (err) {
      setError(extractApiError(err, "Failed to load newsletter studio."));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadDashboard(false);
  }, [loadDashboard]);

  useEffect(() => {
    const t = window.setTimeout(() => {
      setSubPageIndex(0);
      setDebouncedSubQuery(subQuery.trim());
    }, 250);
    return () => window.clearTimeout(t);
  }, [subQuery]);

  const loadSubscribers = useCallback(async (pageIdx: number, q: string) => {
    setSubscribersLoading(true);
    try {
      const res = await fetchAdminNewsletterSubscribers({ page: pageIdx, size: 20, q });
      setSubscribersPage(res);
    } catch (err) {
      setError(extractApiError(err, "Failed to load followers list."));
    } finally {
      setSubscribersLoading(false);
    }
  }, []);

  useEffect(() => {
    if (activeTab === "followers") {
      void loadSubscribers(subPageIndex, debouncedSubQuery);
    }
  }, [activeTab, subPageIndex, debouncedSubQuery, loadSubscribers]);

  const handleRemoveSubscriber = async (id: number) => {
    if (removingSubId !== null) return;
    setRemovingSubId(id);
    setError(null);
    try {
      await deleteAdminNewsletterSubscriber(id);
      await Promise.all([
        loadSubscribers(subPageIndex, debouncedSubQuery),
        loadDashboard(true),
      ]);
    } catch (err) {
      setError(extractApiError(err, "Could not remove follower."));
    } finally {
      setRemovingSubId(null);
    }
  };

  const moveArticle = (index: number, direction: -1 | 1) => {
    const nextIndex = index + direction;
    if (nextIndex < 0 || nextIndex >= selectedArticles.length) return;
    setSelectedArticles((prev) => {
      const copy = [...prev];
      const [moved] = copy.splice(index, 1);
      copy.splice(nextIndex, 0, moved);
      return copy;
    });
  };

  const removeArticle = (id: number) => {
    setSelectedArticles((prev) => prev.filter((a) => a.id !== id));
  };

  const addArticle = (item: DigestArticleItem) => {
    setSelectedArticles((prev) => (prev.some((a) => a.id === item.id) ? prev : [...prev, item]));
  };

  const handleSaveSettings = async (nextAutoEnabled = autoEnabled) => {
    setSavingSettings(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await updateAdminNewsletterSettings({
        autoSendEnabled: nextAutoEnabled,
        autoSendHour: autoHour,
        autoSendMinute: autoMinute,
        autoSendTimezone: autoTimezone,
      });
      setAutoEnabled(updated.autoSendEnabled);
      setDashboard((prev) => (prev ? { ...prev, settings: updated } : prev));
      setNotice(
        updated.autoSendEnabled
          ? `Automatic daily digest enabled (${String(updated.autoSendHour).padStart(2, "0")}:${String(updated.autoSendMinute).padStart(2, "0")} ${updated.autoSendTimezone}).`
          : "Switched to Manual digest review mode."
      );
    } catch (err) {
      setError(extractApiError(err, "Could not update automation settings."));
    } finally {
      setSavingSettings(false);
    }
  };

  const handleSendDigest = async () => {
    if (sending || selectedArticles.length === 0) return;
    setSending(true);
    setError(null);
    setNotice(null);
    try {
      const campaign = await sendAdminNewsletterDigest({
        articleIds: selectedArticles.map((a) => a.id),
        leadSummary: leadSummary.trim(),
        subject: subject.trim(),
      });
      setNotice(
        `Queued "${campaign.subject}" for ${campaign.recipientCount} subscriber${campaign.recipientCount === 1 ? "" : "s"} via Gmail.`
      );
      setLeadSummary("");
      await loadDashboard(false);
    } catch (err) {
      setError(extractApiError(err, "Could not send digest."));
    } finally {
      setSending(false);
    }
  };

  const leadArticle = selectedArticles[0] ?? null;
  const effectiveLeadNote = useMemo(() => {
    if (!leadArticle) return "";
    if (!autoEnabled && leadSummary.trim()) return leadSummary.trim();
    return "";
  }, [autoEnabled, leadArticle, leadSummary]);

  const unselectedRecent = useMemo(() => {
    if (!dashboard) return [];
    const selectedIds = new Set(selectedArticles.map((a) => a.id));
    return dashboard.recentPublishedArticles.filter((a) => !selectedIds.has(a.id));
  }, [dashboard, selectedArticles]);

  const isGmailConnected = Boolean(liveGmail.connected || dashboard?.gmailConnected);
  const connectedGmailEmail = liveGmail.email ?? dashboard?.gmailEmail;

  return (
    <AdminLayout title="Newsletter & Gmail Digest">
      <div className="mx-auto max-w-7xl space-y-6">
        {/* Header */}
        <div className="flex flex-wrap items-start justify-between gap-4 border-b border-zinc-200 pb-5">
          <div>
            <h1 className="font-display text-2xl font-bold text-zinc-900">
              Newsletter &amp; Gmail Digest
            </h1>
            <p className="mt-1 text-sm text-zinc-500">
              Newly published stories load newest-first so your best final story sits at #1.
            </p>
          </div>
          {dashboard && (
            <div className="flex flex-wrap items-center gap-3">
              <div className="rounded-lg border border-zinc-200 bg-white px-3.5 py-2 text-xs">
                <span className="text-zinc-500">Followers: </span>
                <span className="font-mono font-semibold text-zinc-900">
                  {subscribersPage?.activeCount ?? dashboard.activeSubscribers}
                </span>
              </div>
              <div className="flex items-center gap-1 rounded-lg bg-zinc-100 p-1">
                <button
                  type="button"
                  onClick={() => setActiveTab("composer")}
                  className={`cursor-pointer rounded-md px-3 py-1.5 text-xs font-semibold transition ${
                    activeTab === "composer"
                      ? "bg-white text-zinc-900 shadow-xs"
                      : "text-zinc-600 hover:text-zinc-900"
                  }`}
                >
                  Digest Composer
                </button>
                <button
                  type="button"
                  onClick={() => setActiveTab("followers")}
                  className={`cursor-pointer rounded-md px-3 py-1.5 text-xs font-semibold transition ${
                    activeTab === "followers"
                      ? "bg-white text-zinc-900 shadow-xs"
                      : "text-zinc-600 hover:text-zinc-900"
                  }`}
                >
                  Followed List ({subscribersPage?.activeCount ?? dashboard.activeSubscribers})
                </button>
              </div>
            </div>
          )}
        </div>

        <GmailConnectionPanel onSynced={() => void loadDashboard(true)} />

        {error && (
          <div className="rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-800">
            {error}
          </div>
        )}

        {notice && (
          <div className="rounded-lg border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800">
            {notice}
          </div>
        )}

        {loading || !dashboard ? (
          <div className="rounded-xl border border-zinc-200 bg-white p-10 text-center font-mono text-sm text-zinc-400">
            Loading newsletter studio…
          </div>
        ) : activeTab === "followers" ? (
          <div className="space-y-4 rounded-xl border border-zinc-200 bg-white p-5 shadow-xs">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 className="font-display text-base font-semibold text-zinc-900">
                  Followed Subscribers
                </h2>
                <p className="mt-0.5 text-xs text-zinc-500">
                  Includes visitors who followed via email and registered users who opted in.
                  {connectedGmailEmail ? ` Sending via ${connectedGmailEmail}.` : ""}
                </p>
              </div>
              <div className="flex items-center gap-2">
                <input
                  type="text"
                  value={subQuery}
                  onChange={(e) => setSubQuery(e.target.value)}
                  placeholder="Search email…"
                  className="rounded-md border border-zinc-300 bg-white px-3 py-1.5 font-mono text-xs text-zinc-800 outline-none focus:border-indigo-500"
                />
                <button
                  type="button"
                  onClick={() => void loadSubscribers(subPageIndex, debouncedSubQuery)}
                  disabled={subscribersLoading}
                  className="cursor-pointer rounded-md border border-zinc-300 bg-white px-3 py-1.5 text-xs font-medium text-zinc-700 hover:bg-zinc-50"
                >
                  Refresh
                </button>
              </div>
            </div>

            <div className="overflow-x-auto">
              <table className="w-full text-left text-xs">
                <thead>
                  <tr className="border-b border-zinc-200 font-mono text-[10px] uppercase text-zinc-500">
                    <th className="py-2.5 pr-4">Email</th>
                    <th className="py-2.5 pr-4">Status</th>
                    <th className="py-2.5 pr-4">Source</th>
                    <th className="py-2.5 pr-4">Registered User</th>
                    <th className="py-2.5 pr-4">Followed At</th>
                    <th className="py-2.5 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-zinc-100">
                  {subscribersLoading && !subscribersPage ? (
                    <tr>
                      <td colSpan={6} className="py-10 text-center font-mono text-zinc-400">
                        Loading followers…
                      </td>
                    </tr>
                  ) : !subscribersPage || subscribersPage.items.length === 0 ? (
                    <tr>
                      <td colSpan={6} className="py-10 text-center font-mono text-zinc-400">
                        No followers found yet.
                      </td>
                    </tr>
                  ) : (
                    subscribersPage.items.map((sub) => (
                      <tr key={sub.id} className="hover:bg-zinc-50">
                        <td className="py-3 pr-4 font-mono font-medium text-zinc-900">
                          {sub.email}
                        </td>
                        <td className="py-3 pr-4">
                          {sub.subscribed ? (
                            <span className="inline-flex items-center rounded-full bg-emerald-50 px-2.5 py-0.5 font-mono text-[10px] font-semibold text-emerald-700 ring-1 ring-emerald-200">
                              Subscribed
                            </span>
                          ) : (
                            <span className="inline-flex items-center rounded-full bg-zinc-100 px-2.5 py-0.5 font-mono text-[10px] text-zinc-500">
                              Unsubscribed
                            </span>
                          )}
                        </td>
                        <td className="py-3 pr-4 font-mono text-[11px] text-zinc-600">
                          {sub.source}
                        </td>
                        <td className="py-3 pr-4 font-mono text-zinc-700">
                          {sub.readerUsername ? `@${sub.readerUsername}` : "Guest"}
                        </td>
                        <td className="py-3 pr-4 font-mono text-zinc-500">
                          {sub.subscribedAt
                            ? new Date(sub.subscribedAt).toLocaleString()
                            : sub.createdAt
                              ? new Date(sub.createdAt).toLocaleString()
                              : "—"}
                        </td>
                        <td className="py-3 text-right">
                          <button
                            type="button"
                            disabled={removingSubId === sub.id}
                            onClick={() => void handleRemoveSubscriber(sub.id)}
                            className="cursor-pointer rounded border border-rose-200 px-2.5 py-1 text-[11px] font-medium text-rose-600 hover:bg-rose-50 disabled:opacity-40"
                          >
                            {removingSubId === sub.id ? "Removing…" : "Remove"}
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>

            {subscribersPage && subscribersPage.totalPages > 1 && (
              <div className="flex items-center justify-between border-t border-zinc-100 pt-3">
                <span className="font-mono text-xs text-zinc-500">
                  Page {subscribersPage.page + 1} of {subscribersPage.totalPages}
                </span>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    disabled={subPageIndex === 0 || subscribersLoading}
                    onClick={() => setSubPageIndex((p) => Math.max(0, p - 1))}
                    className="cursor-pointer rounded border border-zinc-300 px-3 py-1 font-mono text-xs text-zinc-700 hover:bg-zinc-50 disabled:opacity-40"
                  >
                    Previous
                  </button>
                  <button
                    type="button"
                    disabled={subPageIndex + 1 >= subscribersPage.totalPages || subscribersLoading}
                    onClick={() => setSubPageIndex((p) => p + 1)}
                    className="cursor-pointer rounded border border-zinc-300 px-3 py-1 font-mono text-xs text-zinc-700 hover:bg-zinc-50 disabled:opacity-40"
                  >
                    Next
                  </button>
                </div>
              </div>
            )}
          </div>
        ) : (
          <>
            {!isGmailConnected && (
              <div className="rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-900">
                Click <strong>Connect Gmail</strong> above to authorize Gmail reading &amp; sending.
                (If previously connected before this update, click <strong>Disconnect</strong> then{" "}
                <strong>Connect Gmail</strong> once so Google grants Send access.)
              </div>
            )}

            {/* Pipeline Mode & Automation Control */}
            <div className="rounded-xl border border-zinc-200 bg-white p-5 shadow-xs">
              <div className="flex flex-wrap items-center justify-between gap-4">
                <div>
                  <h2 className="font-display text-base font-semibold text-zinc-900">
                    Pipeline Mode
                  </h2>
                  <p className="mt-0.5 text-xs text-zinc-500">
                    {autoEnabled
                      ? "Fully Automated: sends once daily at the scheduled time using the #1 story's excerpt as its summary."
                      : "Manual Mode: visit this page after publishing, reorder stories, write a #1 summary, and send."}
                  </p>
                </div>

                <div className="flex items-center gap-2 rounded-lg bg-zinc-100 p-1">
                  <button
                    type="button"
                    disabled={savingSettings}
                    onClick={() => void handleSaveSettings(false)}
                    className={`cursor-pointer rounded-md px-3 py-1.5 text-xs font-semibold transition ${
                      !autoEnabled
                        ? "bg-white text-zinc-900 shadow-xs"
                        : "text-zinc-600 hover:text-zinc-900"
                    }`}
                  >
                    Manual Review
                  </button>
                  <button
                    type="button"
                    disabled={savingSettings}
                    onClick={() => void handleSaveSettings(true)}
                    className={`cursor-pointer rounded-md px-3 py-1.5 text-xs font-semibold transition ${
                      autoEnabled
                        ? "bg-indigo-600 text-white shadow-xs"
                        : "text-zinc-600 hover:text-zinc-900"
                    }`}
                  >
                    Fully Automated
                  </button>
                </div>
              </div>

              {autoEnabled && (
                <div className="mt-4 flex flex-wrap items-end gap-4 border-t border-zinc-100 pt-4">
                  <div>
                    <label className="mb-1 block font-mono text-[11px] uppercase text-zinc-500">
                      Daily Send Time
                    </label>
                    <div className="flex items-center gap-1.5">
                      <select
                        value={autoHour}
                        onChange={(e) => setAutoHour(Number(e.target.value))}
                        aria-label="Send hour"
                        className="rounded-md border border-zinc-300 bg-white px-2.5 py-1.5 text-sm text-zinc-900"
                      >
                        {Array.from({ length: 24 }, (_, h) => (
                          <option key={h} value={h}>
                            {String(h).padStart(2, "0")}
                          </option>
                        ))}
                      </select>
                      <span className="font-mono text-zinc-400">:</span>
                      <select
                        value={autoMinute}
                        onChange={(e) => setAutoMinute(Number(e.target.value))}
                        aria-label="Send minute"
                        className="rounded-md border border-zinc-300 bg-white px-2.5 py-1.5 text-sm text-zinc-900"
                      >
                        {[0, 15, 30, 45].map((m) => (
                          <option key={m} value={m}>
                            {String(m).padStart(2, "0")}
                          </option>
                        ))}
                      </select>
                    </div>
                  </div>

                  <div>
                    <label className="mb-1 block font-mono text-[11px] uppercase text-zinc-500">
                      Timezone
                    </label>
                    <select
                      value={autoTimezone}
                      onChange={(e) => setAutoTimezone(e.target.value)}
                      className="rounded-md border border-zinc-300 bg-white px-3 py-1.5 text-sm text-zinc-900"
                    >
                      {TIMEZONES.map((tz) => (
                        <option key={tz} value={tz}>
                          {tz}
                        </option>
                      ))}
                    </select>
                  </div>

                  <button
                    type="button"
                    disabled={savingSettings}
                    onClick={() => void handleSaveSettings(true)}
                    className="cursor-pointer rounded-md bg-zinc-900 px-4 py-1.5 text-xs font-semibold text-white transition hover:bg-zinc-800 disabled:opacity-50"
                  >
                    {savingSettings ? "Saving…" : "Save Schedule"}
                  </button>

                  {dashboard.settings.lastAutoAttemptDate && (
                    <p className="ml-auto font-mono text-xs text-zinc-500">
                      Last auto run: {dashboard.settings.lastAutoAttemptDate}
                    </p>
                  )}
                </div>
              )}
            </div>

            {/* Composer + Live Gmail Preview */}
            <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
              {/* Left: Controls & Order */}
              <div className="space-y-4 lg:col-span-5">
                <div className="rounded-xl border border-zinc-200 bg-white p-5 shadow-xs space-y-4">
                  <div>
                    <label
                      htmlFor="digest-subject"
                      className="mb-1 block font-mono text-xs font-medium uppercase text-zinc-600"
                    >
                      Email Subject
                    </label>
                    <input
                      id="digest-subject"
                      type="text"
                      maxLength={220}
                      value={subject}
                      onChange={(e) => setSubject(e.target.value)}
                      className="w-full rounded-md border border-zinc-300 px-3 py-2 text-sm text-zinc-900 outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-500/20"
                    />
                  </div>

                  <div>
                    <label
                      htmlFor="lead-summary"
                      className="mb-1 block font-mono text-xs font-medium uppercase text-zinc-600"
                    >
                      #1 Lead Story Short Summary{" "}
                      <span className="font-normal text-zinc-400">
                        {autoEnabled ? "(Auto uses #1 excerpt)" : "(optional)"}
                      </span>
                    </label>
                    <textarea
                      id="lead-summary"
                      rows={3}
                      maxLength={1000}
                      disabled={autoEnabled}
                      value={leadSummary}
                      onChange={(e) => setLeadSummary(e.target.value)}
                      placeholder="Write a short highlight shown directly beneath your #1 (best) story. Leave blank to use its excerpt."
                      className="w-full rounded-md border border-zinc-300 px-3 py-2 text-sm text-zinc-900 outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-500/20 disabled:bg-zinc-50 disabled:text-zinc-400"
                    />
                  </div>

                  <div>
                    <div className="mb-2 flex items-center justify-between">
                      <span className="font-mono text-xs font-medium uppercase text-zinc-600">
                        Stories in Digest ({selectedArticles.length})
                      </span>
                      <button
                        type="button"
                        onClick={() => setShowArchivePicker((s) => !s)}
                        className="cursor-pointer text-xs font-medium text-indigo-600 hover:underline"
                      >
                        {showArchivePicker ? "Hide recent list" : "+ Add from recent"}
                      </button>
                    </div>

                    {selectedArticles.length === 0 ? (
                      <div className="rounded-lg border border-dashed border-zinc-300 p-4 text-center text-xs text-zinc-500">
                        No unsent stories queued yet. Publish new articles or add one from recent.
                      </div>
                    ) : (
                      <ul className="space-y-2">
                        {selectedArticles.map((item, idx) => (
                          <li
                            key={item.id}
                            className="flex items-center gap-2.5 rounded-lg border border-zinc-200 bg-zinc-50/70 p-2.5"
                          >
                            <span
                              className={`shrink-0 rounded px-1.5 py-0.5 font-mono text-[10px] font-bold ${
                                idx === 0
                                  ? "bg-indigo-600 text-white"
                                  : "bg-zinc-200 text-zinc-700"
                              }`}
                            >
                              #{idx + 1}
                            </span>
                            <div className="min-w-0 flex-1">
                              <p className="truncate text-xs font-semibold text-zinc-900">
                                {item.title}
                              </p>
                              <p className="truncate text-[11px] text-zinc-500">{item.date}</p>
                            </div>
                            <div className="flex shrink-0 items-center gap-1">
                              <button
                                type="button"
                                disabled={idx === 0}
                                onClick={() => moveArticle(idx, -1)}
                                title="Move up"
                                className="cursor-pointer rounded border border-zinc-200 bg-white px-1.5 py-0.5 text-xs text-zinc-700 hover:bg-zinc-100 disabled:opacity-35"
                              >
                                ↑
                              </button>
                              <button
                                type="button"
                                disabled={idx === selectedArticles.length - 1}
                                onClick={() => moveArticle(idx, 1)}
                                title="Move down"
                                className="cursor-pointer rounded border border-zinc-200 bg-white px-1.5 py-0.5 text-xs text-zinc-700 hover:bg-zinc-100 disabled:opacity-35"
                              >
                                ↓
                              </button>
                              <button
                                type="button"
                                onClick={() => removeArticle(item.id)}
                                title="Remove from digest"
                                className="cursor-pointer rounded border border-zinc-200 bg-white px-1.5 py-0.5 text-xs text-rose-600 hover:bg-rose-50"
                              >
                                ×
                              </button>
                            </div>
                          </li>
                        ))}
                      </ul>
                    )}

                    {showArchivePicker && unselectedRecent.length > 0 && (
                      <div className="mt-3 max-h-44 space-y-1.5 overflow-y-auto rounded-lg border border-zinc-200 bg-white p-2.5">
                        <p className="font-mono text-[10px] uppercase text-zinc-400">
                          Recent Published Stories
                        </p>
                        {unselectedRecent.map((item) => (
                          <div
                            key={item.id}
                            className="flex items-center justify-between gap-2 rounded px-2 py-1 text-xs hover:bg-zinc-50"
                          >
                            <span className="truncate text-zinc-700">
                              {item.title}
                              {item.alreadySent ? " (sent)" : ""}
                            </span>
                            <button
                              type="button"
                              onClick={() => addArticle(item)}
                              className="shrink-0 cursor-pointer font-semibold text-indigo-600 hover:underline"
                            >
                              + Add
                            </button>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>

                  <button
                    type="button"
                    disabled={
                      sending ||
                      selectedArticles.length === 0 ||
                      !isGmailConnected ||
                      dashboard.activeSubscribers === 0
                    }
                    onClick={() => void handleSendDigest()}
                    className="nexora-btn w-full cursor-pointer rounded-xl px-4 py-2.5 text-sm font-semibold disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    {sending
                      ? "Starting Gmail delivery…"
                      : `Send Digest via Gmail (${dashboard.activeSubscribers} subscriber${
                          dashboard.activeSubscribers === 1 ? "" : "s"
                        })`}
                  </button>
                </div>
              </div>

              {/* Right: Live Gmail Preview */}
              <div className="lg:col-span-7">
                <div className="rounded-xl border border-zinc-200 bg-zinc-100 p-4 sm:p-6">
                  <div className="mb-3 flex items-center justify-between text-xs text-zinc-500">
                    <span className="font-mono uppercase tracking-wider">Live Gmail Preview</span>
                    <span>Matches actual email layout</span>
                  </div>

                  <div className="mx-auto max-w-[580px] overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
                    <div className="h-1 bg-gradient-to-r from-[#00A8FF] via-[#3D5AFE] to-[#7C3AED]" />

                    <div className="px-7 pt-7 pb-4">
                      <p className="text-xs font-bold tracking-[0.14em] text-[#3D5AFE] uppercase">
                        NEXORA
                      </p>
                      <h3 className="mt-2 font-display text-2xl font-bold text-[#0B0F1A]">
                        {subject || dashboard.defaultSubject}
                      </h3>
                      <p className="mt-1 text-sm text-slate-500">
                        AI &amp; Technology, dispatched daily
                      </p>
                    </div>

                    {selectedArticles.length === 0 ? (
                      <div className="px-7 py-10 text-center text-sm text-slate-400">
                        Add at least one story on the left to preview the email.
                      </div>
                    ) : (
                      <div className="divide-y divide-slate-200 px-7">
                        {selectedArticles.map((art, idx) => {
                          const thumb = safeImageSrc(art.imagePath);
                          const isLead = idx === 0;
                          const showLeadBox =
                            isLead &&
                            Boolean(effectiveLeadNote) &&
                            effectiveLeadNote !== (art.excerpt || "").trim();
                          return (
                            <div key={art.id} className="py-5">
                              {thumb && (
                                <img
                                  src={thumb}
                                  alt={art.title}
                                  className="mb-3.5 max-h-60 w-full rounded-xl border border-slate-200 object-cover"
                                />
                              )}
                              <h4 className="text-lg font-bold leading-snug text-[#0B0F1A]">
                                {art.title}
                              </h4>
                              {art.excerpt && (
                                <p className="mt-2 text-sm leading-relaxed text-slate-700">
                                  {art.excerpt}
                                </p>
                              )}
                              {showLeadBox && (
                                <div className="mt-3 rounded-r-lg border-l-3 border-[#3D5AFE] bg-slate-50 px-3.5 py-2.5 text-[13px] leading-relaxed text-slate-800">
                                  <span className="mb-1 block text-[10px] font-bold tracking-wider text-[#3D5AFE] uppercase">
                                    Editor&apos;s Quick Summary
                                  </span>
                                  {effectiveLeadNote}
                                </div>
                              )}
                              <span className="mt-3 inline-block text-xs font-semibold text-[#3D5AFE] underline">
                                Read the article →
                              </span>
                            </div>
                          );
                        })}
                      </div>
                    )}

                    <div className="border-t border-slate-200 bg-slate-50 px-7 py-5 text-center text-xs text-slate-500">
                      <p>© {new Date().getFullYear()} Nexora. All rights reserved.</p>
                      <p className="mt-1">
                        No longer want these updates?{" "}
                        <span className="text-[#3D5AFE] underline">Unsubscribe</span>
                      </p>
                    </div>
                  </div>
                </div>
              </div>
            </div>

            {/* Sent History */}
            <div className="rounded-xl border border-zinc-200 bg-white p-5 shadow-xs">
              <div className="mb-3 flex items-center justify-between">
                <h2 className="font-display text-base font-semibold text-zinc-900">
                  Recent Digests
                </h2>
                <button
                  type="button"
                  onClick={() => void loadDashboard(true)}
                  className="cursor-pointer text-xs font-medium text-indigo-600 hover:underline"
                >
                  Refresh status
                </button>
              </div>
              {dashboard.campaigns.length === 0 ? (
                <p className="text-xs text-zinc-500">No email digests have been sent yet.</p>
              ) : (
                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs">
                    <thead>
                      <tr className="border-b border-zinc-200 font-mono text-[10px] uppercase text-zinc-500">
                        <th className="py-2 pr-4">Subject</th>
                        <th className="py-2 pr-4">Mode</th>
                        <th className="py-2 pr-4">Articles</th>
                        <th className="py-2 pr-4">Delivered</th>
                        <th className="py-2 pr-4">Status</th>
                        <th className="py-2">Sent At</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-zinc-100">
                      {dashboard.campaigns.map((c) => (
                        <tr key={c.id}>
                          <td className="py-2.5 pr-4 font-medium text-zinc-900">{c.subject}</td>
                          <td className="py-2.5 pr-4 font-mono text-zinc-600">{c.mode}</td>
                          <td className="py-2.5 pr-4 font-mono text-zinc-600">{c.articleCount}</td>
                          <td className="py-2.5 pr-4 font-mono text-zinc-700">
                            {c.sentCount}/{c.recipientCount}
                            {c.failedCount > 0 ? ` (${c.failedCount} failed)` : ""}
                          </td>
                          <td className="py-2.5 pr-4">
                            <span
                              className={`inline-block rounded-full px-2 py-0.5 font-mono text-[10px] font-semibold ${
                                c.status === "SENT"
                                  ? "bg-emerald-50 text-emerald-700"
                                  : c.status === "SENDING"
                                    ? "bg-indigo-50 text-indigo-700"
                                    : "bg-amber-50 text-amber-800"
                              }`}
                            >
                              {c.status}
                            </span>
                            {c.errorSummary && (
                              <p className="mt-0.5 max-w-xs truncate text-[11px] text-rose-600" title={c.errorSummary}>
                                {c.errorSummary}
                              </p>
                            )}
                          </td>
                          <td className="py-2.5 font-mono text-zinc-500">
                            {c.sentAt ? new Date(c.sentAt).toLocaleString() : "—"}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          </>
        )}
      </div>
    </AdminLayout>
  );
}
