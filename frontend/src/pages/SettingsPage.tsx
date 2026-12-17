import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import Header from "../components/Header";
import Footer from "../components/Footer";
import { isSafeAvatarUrl, refreshAuthSession } from "../lib/auth";
import { useArticles } from "../lib/store";
import {
  fetchUserProfile,
  resetUserAvatar,
  updateUserProfile,
  uploadUserAvatar,
} from "../lib/userApi";
import type { Article, UserProfile } from "../types";

async function resizeAvatarIfNeeded(file: File): Promise<File> {
  if (file.type === "image/gif" || file.size <= 250 * 1024) {
    return file;
  }

  return new Promise((resolve) => {
    const img = new Image();
    const objectUrl = URL.createObjectURL(file);
    img.onload = () => {
      try {
        const maxDim = 256;
        const scale = Math.min(maxDim / img.width, maxDim / img.height, 1);
        const w = Math.max(1, Math.round(img.width * scale));
        const h = Math.max(1, Math.round(img.height * scale));
        const canvas = document.createElement("canvas");
        canvas.width = w;
        canvas.height = h;
        const ctx = canvas.getContext("2d");
        if (!ctx) {
          resolve(file);
          return;
        }
        ctx.drawImage(img, 0, 0, w, h);
        const outputType = file.type === "image/png" ? "image/png" : "image/jpeg";
        canvas.toBlob(
          (blob) => {
            if (!blob || blob.size >= file.size) {
              resolve(file);
              return;
            }
            const ext = outputType === "image/png" ? "png" : "jpg";
            resolve(new File([blob], `avatar.${ext}`, { type: outputType }));
          },
          outputType,
          0.9
        );
      } finally {
        URL.revokeObjectURL(objectUrl);
      }
    };
    img.onerror = () => {
      URL.revokeObjectURL(objectUrl);
      resolve(file);
    };
    img.src = objectUrl;
  });
}

function parseError(err: unknown, fallback: string): string {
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

export default function SettingsPage() {
  const navigate = useNavigate();
  const { articles } = useArticles();
  const publishedArticles = articles.filter((a) => a.status === "PUBLISHED");

  const fileInputRef = useRef<HTMLInputElement>(null);
  const [query, setQuery] = useState("");
  const [profile, setProfile] = useState<UserProfile | null>(null);
  const [email, setEmail] = useState("");
  const [loading, setLoading] = useState(true);
  const [savingProfile, setSavingProfile] = useState(false);
  const [uploadingAvatar, setUploadingAvatar] = useState(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchUserProfile()
      .then((res) => {
        setProfile(res);
        setEmail(res.email ?? "");
      })
      .catch((err) => setError(parseError(err, "Could not load account settings.")))
      .finally(() => setLoading(false));
  }, []);

  const avatarSrc =
    profile?.avatarUrl && isSafeAvatarUrl(profile.avatarUrl) ? profile.avatarUrl : "/user-icon.png";

  const handleAvatarChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const picked = e.target.files?.[0];
    e.target.value = "";
    if (!picked) return;

    setUploadingAvatar(true);
    setError(null);
    setStatusMessage(null);

    try {
      const prepared = await resizeAvatarIfNeeded(picked);
      const updated = await uploadUserAvatar(prepared);
      setProfile(updated);
      await refreshAuthSession(true);
      setStatusMessage("Profile picture updated.");
    } catch (err) {
      setError(parseError(err, "Could not upload profile picture."));
    } finally {
      setUploadingAvatar(false);
    }
  };

  const handleResetAvatar = async () => {
    setUploadingAvatar(true);
    setError(null);
    setStatusMessage(null);
    try {
      const updated = await resetUserAvatar();
      setProfile(updated);
      await refreshAuthSession(true);
      setStatusMessage("Restored default Nexora profile icon.");
    } catch (err) {
      setError(parseError(err, "Could not reset profile picture."));
    } finally {
      setUploadingAvatar(false);
    }
  };

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    setSavingProfile(true);
    setError(null);
    setStatusMessage(null);

    try {
      const updated = await updateUserProfile({ email: email.trim() });
      setProfile(updated);
      setEmail(updated.email ?? "");
      await refreshAuthSession(true);
      setStatusMessage("Account settings saved.");
    } catch (err) {
      setError(parseError(err, "Could not save settings."));
    } finally {
      setSavingProfile(false);
    }
  };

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

      <main className="mx-auto max-w-3xl px-4 py-10 sm:px-6">
        <div className="mb-8 flex flex-wrap items-center justify-between gap-4">
          <div>
            <p className="nexora-text-gradient font-mono text-xs font-semibold uppercase tracking-widest">
              Account &amp; Profile
            </p>
            <h1 className="mt-1 font-display text-3xl font-bold text-[#0B0F1A]">Settings</h1>
            <p className="mt-1 text-sm text-slate-500">
              Customize your profile icon, contact email, and personalization preferences.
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
          <div className="rounded-xl border border-slate-200 bg-white p-10 text-center font-mono text-sm text-slate-400">
            Loading settings…
          </div>
        ) : (
          <div className="space-y-6">
            {/* Profile Picture */}
            <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
              <h2 className="font-display text-base font-semibold text-[#0B0F1A]">
                Profile picture
              </h2>
              <p className="mt-1 text-sm text-slate-500">
                Shown in the upper-right header and your profile menu. Uses the Nexora icon by default.
              </p>

              <div className="mt-5 flex flex-wrap items-center gap-5">
                <div className="nexora-ring-avatar h-20 w-20 shrink-0 rounded-full p-[3px] shadow-md">
                  <div className="h-full w-full overflow-hidden rounded-full bg-white">
                    <img
                      src={avatarSrc}
                      alt="Profile preview"
                      className="h-full w-full object-cover"
                    />
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-3">
                  <input
                    ref={fileInputRef}
                    type="file"
                    accept="image/png,image/jpeg,image/webp,image/gif"
                    onChange={(e) => void handleAvatarChange(e)}
                    className="hidden"
                  />
                  <button
                    type="button"
                    disabled={uploadingAvatar}
                    onClick={() => fileInputRef.current?.click()}
                    className="nexora-btn cursor-pointer rounded-md px-4 py-2 text-sm font-medium disabled:opacity-60"
                  >
                    {uploadingAvatar ? "Uploading…" : "Upload picture"}
                  </button>

                  {profile?.avatarUrl && (
                    <button
                      type="button"
                      disabled={uploadingAvatar}
                      onClick={() => void handleResetAvatar()}
                      className="nexora-border-pill cursor-pointer rounded-md px-3.5 py-2 text-sm font-medium text-slate-700 disabled:opacity-60"
                    >
                      Use default icon
                    </button>
                  )}
                </div>
              </div>
              <p className="mt-3 font-mono text-[11px] text-slate-400">
                Supports PNG, JPG, WEBP, or GIF. Large photos are automatically resized for fast loading.
              </p>
            </section>

            {/* Account Details */}
            <form
              onSubmit={handleSaveProfile}
              className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm"
            >
              <h2 className="font-display text-base font-semibold text-[#0B0F1A]">
                Account identity
              </h2>
              <div className="mt-4 space-y-4">
                <div>
                  <label className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-500">
                    Username
                  </label>
                  <input
                    type="text"
                    readOnly
                    value={`@${profile?.username ?? ""}`}
                    className="w-full cursor-not-allowed rounded-md border border-slate-200 bg-slate-50 px-3 py-2 font-mono text-sm text-slate-500"
                  />
                </div>

                <div>
                  <label
                    htmlFor="settings-email"
                    className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                  >
                    Email address
                  </label>
                  <input
                    id="settings-email"
                    type="email"
                    maxLength={120}
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="you@example.com"
                    className="nexora-input w-full rounded-md px-3 py-2 text-sm text-[#0B0F1A]"
                  />
                  <p className="mt-1 font-mono text-[11px] text-slate-400">
                    Displayed beneath your username in the profile dropdown menu.
                  </p>
                </div>
              </div>

              {error && (
                <div className="mt-4 rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 ring-1 ring-red-200">
                  {error}
                </div>
              )}

              {statusMessage && (
                <div className="mt-4 rounded-md bg-emerald-50 px-4 py-3 text-sm text-emerald-700 ring-1 ring-emerald-200">
                  {statusMessage}
                </div>
              )}

              <div className="mt-5 flex justify-end">
                <button
                  type="submit"
                  disabled={savingProfile}
                  className="nexora-btn cursor-pointer rounded-md px-5 py-2 text-sm font-semibold disabled:opacity-60"
                >
                  {savingProfile ? "Saving…" : "Save settings"}
                </button>
              </div>
            </form>

            {/* Quick Link to Reading Preferences */}
            <section className="nexora-border-card flex flex-wrap items-center justify-between gap-4 rounded-xl p-6 shadow-sm">
              <div>
                <h2 className="font-display text-base font-semibold text-[#0B0F1A]">
                  Reading Preferences
                </h2>
                <p className="mt-0.5 text-sm text-slate-500">
                  Tune topics, reading depth, technical level, and media format for your For You feed.
                </p>
              </div>
              <Link
                to="/preferences"
                className="nexora-btn rounded-md px-4 py-2 font-mono text-xs font-medium"
              >
                Edit preferences
              </Link>
            </section>
          </div>
        )}
      </main>

      <Footer />
    </div>
  );
}
