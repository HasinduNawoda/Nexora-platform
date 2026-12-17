import { useEffect, useRef, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import Header from "../components/Header";
import Footer from "../components/Footer";
import { setAuthToken } from "../lib/api";
import PreferencesEditor from "../components/PreferencesEditor";
import SettingsActivitySection from "../components/SettingsActivitySection";
import SettingsDangerSection from "../components/SettingsDangerSection";
import SettingsFeedSection from "../components/SettingsFeedSection";
import { isSafeAvatarUrl, refreshAuthSession } from "../lib/auth";
import { useArticles } from "../lib/store";
import {
  changeUserPassword,
  fetchUserProfile,
  resetUserAvatar,
  updateUserProfile,
  uploadUserAvatar,
} from "../lib/userApi";
import type { Article, UserProfile } from "../types";

type SettingsSectionId = "profile" | "preferences" | "activity" | "feed" | "danger";

const SETTINGS_SECTIONS: { id: SettingsSectionId; label: string; description: string }[] = [
  { id: "profile", label: "Profile", description: "Avatar, email & password" },
  { id: "preferences", label: "Preferences", description: "Topics & ML signals" },
  { id: "activity", label: "Activity", description: "Likes & comments" },
  { id: "feed", label: "Feed", description: "Ema & reading mode" },
  { id: "danger", label: "Danger Zone", description: "Delete account" },
];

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
  const location = useLocation();
  const { articles } = useArticles();
  const publishedArticles = articles.filter((a) => a.status === "PUBLISHED");

  const fileInputRef = useRef<HTMLInputElement>(null);
  const [query, setQuery] = useState("");
  const [activeSection, setActiveSection] = useState<SettingsSectionId>("profile");

  const [profile, setProfile] = useState<UserProfile | null>(null);
  const [email, setEmail] = useState("");
  const [loading, setLoading] = useState(true);
  const [savingProfile, setSavingProfile] = useState(false);
  const [uploadingAvatar, setUploadingAvatar] = useState(false);
  const [profileMessage, setProfileMessage] = useState<string | null>(null);
  const [profileError, setProfileError] = useState<string | null>(null);

  const [currentPassword, setCurrentPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [showPasswords, setShowPasswords] = useState(false);
  const [changingPassword, setChangingPassword] = useState(false);
  const [passwordMessage, setPasswordMessage] = useState<string | null>(null);
  const [passwordError, setPasswordError] = useState<string | null>(null);

  useEffect(() => {
    fetchUserProfile()
      .then((res) => {
        setProfile(res);
        setEmail(res.email ?? "");
      })
      .catch((err) => setProfileError(parseError(err, "Could not load account settings.")))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    if (loading) return;
    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            setActiveSection(entry.target.id as SettingsSectionId);
            break;
          }
        }
      },
      { rootMargin: "-20% 0px -65% 0px", threshold: 0.05 }
    );

    for (const sec of SETTINGS_SECTIONS) {
      const el = document.getElementById(sec.id);
      if (el) observer.observe(el);
    }

    return () => observer.disconnect();
  }, [loading]);

  useEffect(() => {
    if (loading || !location.hash) return;
    const targetId = location.hash.replace(/^#/, "") as SettingsSectionId;
    if (SETTINGS_SECTIONS.some((s) => s.id === targetId)) {
      setActiveSection(targetId);
      const el = document.getElementById(targetId);
      if (el) {
        requestAnimationFrame(() => el.scrollIntoView({ behavior: "smooth", block: "start" }));
      }
    }
  }, [loading, location.hash]);

  const jumpToSection = (id: SettingsSectionId) => {
    setActiveSection(id);
    const el = document.getElementById(id);
    if (el) {
      el.scrollIntoView({ behavior: "smooth", block: "start" });
    }
  };

  const avatarSrc =
    profile?.avatarUrl && isSafeAvatarUrl(profile.avatarUrl) ? profile.avatarUrl : "/user-icon.png";

  const handleAvatarChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const picked = e.target.files?.[0];
    e.target.value = "";
    if (!picked) return;

    setUploadingAvatar(true);
    setProfileError(null);
    setProfileMessage(null);

    try {
      const prepared = await resizeAvatarIfNeeded(picked);
      const updated = await uploadUserAvatar(prepared);
      setProfile(updated);
      await refreshAuthSession(true);
      setProfileMessage("Profile picture updated.");
    } catch (err) {
      setProfileError(parseError(err, "Could not upload profile picture."));
    } finally {
      setUploadingAvatar(false);
    }
  };

  const handleResetAvatar = async () => {
    setUploadingAvatar(true);
    setProfileError(null);
    setProfileMessage(null);
    try {
      const updated = await resetUserAvatar();
      setProfile(updated);
      await refreshAuthSession(true);
      setProfileMessage("Restored default Nexora profile icon.");
    } catch (err) {
      setProfileError(parseError(err, "Could not reset profile picture."));
    } finally {
      setUploadingAvatar(false);
    }
  };

  const handleSaveProfile = async (e: React.FormEvent) => {
    e.preventDefault();
    setSavingProfile(true);
    setProfileError(null);
    setProfileMessage(null);

    try {
      const updated = await updateUserProfile({ email: email.trim() });
      setProfile(updated);
      setEmail(updated.email ?? "");
      await refreshAuthSession(true);
      setProfileMessage("Email settings saved.");
    } catch (err) {
      setProfileError(parseError(err, "Could not save profile."));
    } finally {
      setSavingProfile(false);
    }
  };

  const handleChangePassword = async (e: React.FormEvent) => {
    e.preventDefault();
    setPasswordError(null);
    setPasswordMessage(null);

    if (!currentPassword) {
      setPasswordError("Please enter your current password.");
      return;
    }
    if (newPassword.length < 8 || newPassword.length > 72) {
      setPasswordError("New password must be between 8 and 72 characters.");
      return;
    }
    if (newPassword !== confirmPassword) {
      setPasswordError("New passwords do not match.");
      return;
    }

    setChangingPassword(true);
    try {
      const res = await changeUserPassword({ currentPassword, newPassword });
      if (res.token) {
        setAuthToken(res.token);
      }
      setCurrentPassword("");
      setNewPassword("");
      setConfirmPassword("");
      setPasswordMessage(res.message || "Password updated.");
    } catch (err) {
      setPasswordError(parseError(err, "Could not update password."));
    } finally {
      setChangingPassword(false);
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
        showCategoryNav={false}
      />

      <main className="mx-auto max-w-5xl px-4 py-10 sm:px-6">
        <div className="mb-8 border-b border-slate-200 pb-6">
          <p className="nexora-text-gradient font-mono text-xs font-semibold uppercase tracking-widest">
            Account &amp; Workspace
          </p>
          <h1 className="mt-1 font-display text-3xl font-bold text-[#0B0F1A]">Settings</h1>
          <p className="mt-1 text-sm text-slate-500">
            Manage your profile, personalization preferences, activity, reading experience, and account.
          </p>
        </div>

        {loading ? (
          <div className="rounded-xl border border-slate-200 bg-white p-10 text-center font-mono text-sm text-slate-400">
            Loading settings…
          </div>
        ) : (
          <div className="grid grid-cols-1 gap-8 md:grid-cols-[230px_1fr]">
            {/* Left Quick Links Sidebar */}
            <aside className="md:sticky md:top-24 md:self-start">
              <nav
                aria-label="Settings sections"
                className="flex gap-2 overflow-x-auto pb-2 md:flex-col md:gap-1.5 md:overflow-visible md:pb-0"
              >
                {SETTINGS_SECTIONS.map((sec) => {
                  const isActive = activeSection === sec.id;
                  const isDanger = sec.id === "danger";
                  return (
                    <button
                      key={sec.id}
                      type="button"
                      onClick={() => jumpToSection(sec.id)}
                      className={`shrink-0 cursor-pointer rounded-xl px-3.5 py-2.5 text-left transition ${
                        isActive
                          ? isDanger
                            ? "border border-rose-300 bg-rose-50 text-rose-700 shadow-xs"
                            : "nexora-border-card-tinted text-[#0B0F1A]"
                          : isDanger
                            ? "border border-transparent text-rose-600 hover:bg-rose-50/70"
                            : "border border-transparent text-slate-600 hover:bg-white hover:text-[#0B0F1A]"
                      }`}
                    >
                      <p className="font-display text-sm font-semibold">{sec.label}</p>
                      <p className="hidden text-[11px] text-slate-400 md:block">{sec.description}</p>
                    </button>
                  );
                })}
              </nav>
            </aside>

            {/* Main Sections */}
            <div className="space-y-10">
              {/* 1. PROFILE */}
              <section id="profile" className="scroll-mt-24 space-y-6">
                <div>
                  <h2 className="font-display text-xl font-bold text-[#0B0F1A]">Profile</h2>
                  <p className="text-sm text-slate-500">
                    Your permanent username, profile photo, contact email, and password.
                  </p>
                </div>

                {/* Profile Picture */}
                <div className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
                  <h3 className="font-display text-base font-semibold text-[#0B0F1A]">
                    Profile picture
                  </h3>
                  <p className="mt-1 text-sm text-slate-500">
                    Shown in the upper-right header and your profile menu. Uses the Nexora icon by default.
                  </p>

                  <div className="mt-5 flex flex-wrap items-center gap-5">
                    <div className="h-20 w-20 shrink-0 overflow-hidden rounded-full bg-white shadow-sm">
                      <img
                        src={avatarSrc}
                        alt="Profile preview"
                        className="h-full w-full object-cover"
                      />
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
                </div>

                {/* Identity & Email */}
                <form
                  onSubmit={handleSaveProfile}
                  className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm"
                >
                  <h3 className="font-display text-base font-semibold text-[#0B0F1A]">
                    Identity &amp; Email
                  </h3>
                  <div className="mt-4 space-y-4">
                    <div>
                      <label className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-500">
                        Username <span className="font-normal text-slate-400">(permanent)</span>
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
                        Displayed in your profile menu and saved for future notifications.
                      </p>
                    </div>
                  </div>

                  {profileError && (
                    <div className="mt-4 rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 ring-1 ring-red-200">
                      {profileError}
                    </div>
                  )}

                  {profileMessage && (
                    <div className="mt-4 rounded-md bg-emerald-50 px-4 py-3 text-sm text-emerald-700 ring-1 ring-emerald-200">
                      {profileMessage}
                    </div>
                  )}

                  <div className="mt-5 flex justify-end">
                    <button
                      type="submit"
                      disabled={savingProfile}
                      className="nexora-btn cursor-pointer rounded-md px-5 py-2 text-sm font-semibold disabled:opacity-60"
                    >
                      {savingProfile ? "Saving…" : "Save email"}
                    </button>
                  </div>
                </form>

                {/* Password Change (inside Profile) */}
                <form
                  onSubmit={handleChangePassword}
                  className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm"
                >
                  <div className="flex items-center justify-between gap-3">
                    <div>
                      <h3 className="font-display text-base font-semibold text-[#0B0F1A]">
                        Change password
                      </h3>
                      <p className="mt-0.5 text-sm text-slate-500">
                        Verify your current password before setting a new one.
                      </p>
                    </div>
                    <button
                      type="button"
                      onClick={() => setShowPasswords((v) => !v)}
                      className="cursor-pointer font-mono text-xs text-slate-500 hover:text-[#0B0F1A]"
                    >
                      {showPasswords ? "Hide" : "Show"}
                    </button>
                  </div>

                  <div className="mt-4 space-y-4">
                    <div>
                      <label
                        htmlFor="current-password"
                        className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                      >
                        Current password
                      </label>
                      <input
                        id="current-password"
                        type={showPasswords ? "text" : "password"}
                        autoComplete="current-password"
                        value={currentPassword}
                        onChange={(e) => setCurrentPassword(e.target.value)}
                        required
                        className="nexora-input w-full rounded-md px-3 py-2 text-sm text-[#0B0F1A]"
                      />
                    </div>

                    <div className="grid gap-4 sm:grid-cols-2">
                      <div>
                        <label
                          htmlFor="new-password"
                          className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                        >
                          New password
                        </label>
                        <input
                          id="new-password"
                          type={showPasswords ? "text" : "password"}
                          autoComplete="new-password"
                          maxLength={72}
                          value={newPassword}
                          onChange={(e) => setNewPassword(e.target.value)}
                          placeholder="8–72 characters"
                          required
                          className="nexora-input w-full rounded-md px-3 py-2 text-sm text-[#0B0F1A]"
                        />
                      </div>

                      <div>
                        <label
                          htmlFor="confirm-new-password"
                          className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                        >
                          Confirm new password
                        </label>
                        <input
                          id="confirm-new-password"
                          type={showPasswords ? "text" : "password"}
                          autoComplete="new-password"
                          maxLength={72}
                          value={confirmPassword}
                          onChange={(e) => setConfirmPassword(e.target.value)}
                          placeholder="Repeat new password"
                          required
                          className="nexora-input w-full rounded-md px-3 py-2 text-sm text-[#0B0F1A]"
                        />
                      </div>
                    </div>
                  </div>

                  {passwordError && (
                    <div className="mt-4 rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 ring-1 ring-red-200">
                      {passwordError}
                    </div>
                  )}

                  {passwordMessage && (
                    <div className="mt-4 rounded-md bg-emerald-50 px-4 py-3 text-sm text-emerald-700 ring-1 ring-emerald-200">
                      {passwordMessage}
                    </div>
                  )}

                  <div className="mt-5 flex justify-end">
                    <button
                      type="submit"
                      disabled={changingPassword}
                      className="nexora-btn cursor-pointer rounded-md px-5 py-2 text-sm font-semibold disabled:opacity-60"
                    >
                      {changingPassword ? "Updating…" : "Update password"}
                    </button>
                  </div>
                </form>
              </section>

              {/* 2. PREFERENCES */}
              <section id="preferences" className="scroll-mt-24 space-y-6">
                <div>
                  <h2 className="font-display text-xl font-bold text-[#0B0F1A]">Preferences</h2>
                  <p className="mt-1 text-sm text-slate-500">
                    Choose the topics and characteristics used to rank your For You feed.
                  </p>
                </div>
                <PreferencesEditor showForYouLinkOnSave />
              </section>

              {/* 3. ACTIVITY */}
              <section id="activity" className="scroll-mt-24 space-y-6">
                <div>
                  <h2 className="font-display text-xl font-bold text-[#0B0F1A]">Activity</h2>
                  <p className="mt-1 text-sm text-slate-500">
                    Review and manage your liked articles and discussion responses.
                  </p>
                </div>
                <SettingsActivitySection />
              </section>

              {/* 4. FEED */}
              <section id="feed" className="scroll-mt-24 space-y-6">
                <div>
                  <h2 className="font-display text-xl font-bold text-[#0B0F1A]">Feed</h2>
                  <p className="mt-1 text-sm text-slate-500">
                    Customize Ema AI visibility, article text size, and dismissed stories.
                  </p>
                </div>
                <SettingsFeedSection />
              </section>

              {/* 5. DANGER ZONE */}
              <section id="danger" className="scroll-mt-24 space-y-6">
                <div>
                  <h2 className="font-display text-xl font-bold text-rose-700">Danger Zone</h2>
                  <p className="mt-1 text-sm text-rose-600/90">
                    Irreversible account actions.
                  </p>
                </div>
                <SettingsDangerSection username={profile?.username ?? ""} />
              </section>
            </div>
          </div>
        )}
      </main>

      <Footer />
    </div>
  );
}
