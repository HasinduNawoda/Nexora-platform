import { useEffect, useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import Header from "../components/Header";
import Footer from "../components/Footer";
import { useCategories } from "../lib/categories";
import { useArticles } from "../lib/store";
import { fetchUserPreferences, saveUserPreferences } from "../lib/userApi";
import type { Article, MediaFormat, ReadingDepth, TechnicalLevel } from "../types";

const DEPTH_OPTIONS: { value: ReadingDepth; label: string; desc: string }[] = [
  { value: "ANY", label: "Any length", desc: "Mix of quick updates and deep dives" },
  { value: "QUICK_BRIEF", label: "Quick brief", desc: "1–3 min fast signal" },
  { value: "STANDARD", label: "Standard", desc: "4–7 min balanced reads" },
  { value: "DEEP_DIVE", label: "Deep dive", desc: "8+ min thorough analysis" },
];

const TECH_OPTIONS: { value: TechnicalLevel; label: string; desc: string }[] = [
  { value: "ANY", label: "All levels", desc: "Broad tech & engineering coverage" },
  { value: "FOUNDATIONAL", label: "Foundational", desc: "Clear explainers & high-level takeaways" },
  { value: "PRACTITIONER", label: "Practitioner", desc: "Architecture, code, security & tooling" },
  { value: "DEEP_RESEARCH", label: "Deep research", desc: "Papers, benchmarks & systems internals" },
];

const MEDIA_OPTIONS: { value: MediaFormat; label: string; desc: string }[] = [
  { value: "BALANCED", label: "Balanced", desc: "All article formats" },
  { value: "TEXT_FOCUSED", label: "Text-focused", desc: "Clean written analysis" },
  { value: "VIDEO_HEAVY", label: "Visual & Video", desc: "Demos, diagrams & embeds" },
  { value: "AUDIO_FRIENDLY", label: "Audio-friendly", desc: "Stories with audio blocks" },
];

export default function UserPreferencesPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const isOnboarding = searchParams.get("onboarding") === "1";

  const { categories } = useCategories();
  const { articles } = useArticles();
  const publishedArticles = articles.filter((a) => a.status === "PUBLISHED");

  const [query, setQuery] = useState("");
  const [selectedCategoryIds, setSelectedCategoryIds] = useState<number[]>([]);
  const [preferredDepth, setPreferredDepth] = useState<ReadingDepth>("ANY");
  const [preferredTechLevel, setPreferredTechLevel] = useState<TechnicalLevel>("ANY");
  const [preferredMediaFormat, setPreferredMediaFormat] = useState<MediaFormat>("BALANCED");

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    fetchUserPreferences()
      .then((pref) => {
        setSelectedCategoryIds(pref.categoryIds);
        setPreferredDepth(pref.preferredDepth);
        setPreferredTechLevel(pref.preferredTechLevel);
        setPreferredMediaFormat(pref.preferredMediaFormat);
      })
      .catch((err) => {
        setError(err instanceof Error ? err.message : "Failed to load preferences.");
      })
      .finally(() => setLoading(false));
  }, []);

  const toggleCategory = (id: number) => {
    setSaved(false);
    setSelectedCategoryIds((prev) =>
      prev.includes(id) ? prev.filter((item) => item !== id) : [...prev, id]
    );
  };

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setSaved(false);
    setError(null);
    try {
      await saveUserPreferences({
        categoryIds: selectedCategoryIds,
        preferredDepth,
        preferredTechLevel,
        preferredMediaFormat,
        onboardingCompleted: true,
      });
      setSaved(true);
      if (isOnboarding) {
        navigate("/for-you", { replace: true });
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to save preferences.");
    } finally {
      setSaving(false);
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
            <p className="font-mono text-xs uppercase tracking-widest text-[#3D5AFE]">
              {isOnboarding ? "Step 1 · Personalize your signal" : "Personalization profile"}
            </p>
            <h1 className="mt-1 font-display text-3xl font-bold text-[#0B0F1A]">
              Reading Preferences
            </h1>
            <p className="mt-1 text-sm text-slate-500">
              Choose the topics and characteristics used to rank your For You feed.
            </p>
          </div>
          {!isOnboarding && (
            <Link
              to="/for-you"
              className="rounded-md border border-slate-200 bg-white px-3.5 py-2 font-mono text-xs font-medium text-slate-700 hover:border-slate-300"
            >
              ← Back to For You
            </Link>
          )}
        </div>

        {loading ? (
          <div className="rounded-xl border border-slate-200 bg-white p-10 text-center font-mono text-sm text-slate-400">
            Loading your preferences…
          </div>
        ) : (
          <form onSubmit={handleSave} className="space-y-6">
            {/* Topics */}
            <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
              <h2 className="font-display text-base font-semibold text-[#0B0F1A]">
                1. Topics of interest
              </h2>
              <p className="mt-1 text-sm text-slate-500">
                Select one or more categories you want prioritized.
              </p>
              <div className="mt-4 flex flex-wrap gap-2">
                {categories.map((cat) => {
                  const active = selectedCategoryIds.includes(cat.id);
                  return (
                    <button
                      key={cat.id}
                      type="button"
                      onClick={() => toggleCategory(cat.id)}
                      className={`cursor-pointer rounded-full px-4 py-1.5 font-mono text-xs font-medium uppercase tracking-wide transition ${
                        active
                          ? "bg-[#3D5AFE] text-white shadow-sm"
                          : "border border-slate-200 bg-slate-50 text-slate-600 hover:border-slate-300"
                      }`}
                    >
                      {cat.name}
                    </button>
                  );
                })}
              </div>
            </section>

            {/* Reading Depth */}
            <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
              <h2 className="font-display text-base font-semibold text-[#0B0F1A]">
                2. Preferred reading depth
              </h2>
              <div className="mt-4 grid gap-3 sm:grid-cols-2">
                {DEPTH_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    onClick={() => {
                      setSaved(false);
                      setPreferredDepth(opt.value);
                    }}
                    className={`cursor-pointer rounded-lg border p-3.5 text-left transition ${
                      preferredDepth === opt.value
                        ? "border-[#3D5AFE] bg-[#3D5AFE]/5 ring-1 ring-[#3D5AFE]"
                        : "border-slate-200 hover:border-slate-300"
                    }`}
                  >
                    <p className="font-display text-sm font-semibold text-[#0B0F1A]">{opt.label}</p>
                    <p className="mt-0.5 text-xs text-slate-500">{opt.desc}</p>
                  </button>
                ))}
              </div>
            </section>

            {/* Technical Level */}
            <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
              <h2 className="font-display text-base font-semibold text-[#0B0F1A]">
                3. Technical level
              </h2>
              <div className="mt-4 grid gap-3 sm:grid-cols-2">
                {TECH_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    onClick={() => {
                      setSaved(false);
                      setPreferredTechLevel(opt.value);
                    }}
                    className={`cursor-pointer rounded-lg border p-3.5 text-left transition ${
                      preferredTechLevel === opt.value
                        ? "border-[#3D5AFE] bg-[#3D5AFE]/5 ring-1 ring-[#3D5AFE]"
                        : "border-slate-200 hover:border-slate-300"
                    }`}
                  >
                    <p className="font-display text-sm font-semibold text-[#0B0F1A]">{opt.label}</p>
                    <p className="mt-0.5 text-xs text-slate-500">{opt.desc}</p>
                  </button>
                ))}
              </div>
            </section>

            {/* Media Format */}
            <section className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
              <h2 className="font-display text-base font-semibold text-[#0B0F1A]">
                4. Preferred media format
              </h2>
              <div className="mt-4 grid gap-3 sm:grid-cols-2">
                {MEDIA_OPTIONS.map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    onClick={() => {
                      setSaved(false);
                      setPreferredMediaFormat(opt.value);
                    }}
                    className={`cursor-pointer rounded-lg border p-3.5 text-left transition ${
                      preferredMediaFormat === opt.value
                        ? "border-[#3D5AFE] bg-[#3D5AFE]/5 ring-1 ring-[#3D5AFE]"
                        : "border-slate-200 hover:border-slate-300"
                    }`}
                  >
                    <p className="font-display text-sm font-semibold text-[#0B0F1A]">{opt.label}</p>
                    <p className="mt-0.5 text-xs text-slate-500">{opt.desc}</p>
                  </button>
                ))}
              </div>
            </section>

            {error && (
              <div className="rounded-md bg-red-50 px-4 py-3 text-sm text-red-700 ring-1 ring-red-200">
                {error}
              </div>
            )}

            {saved && (
              <div className="flex flex-wrap items-center justify-between gap-3 rounded-md bg-emerald-50 px-4 py-3 text-sm text-emerald-700 ring-1 ring-emerald-200">
                <span>Preferences saved. Your recommendation profile has been updated.</span>
                <Link to="/for-you" className="font-semibold underline hover:text-emerald-900">
                  View For You feed →
                </Link>
              </div>
            )}

            <div className="flex items-center justify-end gap-3">
              <button
                type="submit"
                disabled={saving}
                className="cursor-pointer rounded-md bg-[#0B0F1A] px-5 py-2.5 text-sm font-semibold text-white transition hover:bg-[#1a2238] disabled:opacity-60"
              >
                {saving ? "Saving…" : isOnboarding ? "Save & open For You" : "Save preferences"}
              </button>
            </div>
          </form>
        )}
      </main>

      <Footer />
    </div>
  );
}
