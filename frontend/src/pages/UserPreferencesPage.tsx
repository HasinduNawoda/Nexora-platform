import { useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import Header from "../components/Header";
import Footer from "../components/Footer";
import PreferencesEditor from "../components/PreferencesEditor";
import { useArticles } from "../lib/store";
import type { Article } from "../types";

export default function UserPreferencesPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const isOnboarding = searchParams.get("onboarding") === "1";

  const { articles } = useArticles();
  const publishedArticles = articles.filter((a) => a.status === "PUBLISHED");
  const [query, setQuery] = useState("");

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

      <main className="mx-auto max-w-3xl px-4 py-10 sm:px-6">
        <div className="mb-8">
          <p className="nexora-text-gradient font-mono text-xs font-semibold uppercase tracking-widest">
            {isOnboarding ? "Step 1 · Personalize your signal" : "Personalization profile"}
          </p>
          <h1 className="mt-1 font-display text-3xl font-bold text-[#0B0F1A]">
            Reading Preferences
          </h1>
          <p className="mt-1 text-sm text-slate-500">
            Choose the topics and characteristics used to rank your For You feed.
          </p>
        </div>

        <PreferencesEditor
          isOnboarding={isOnboarding}
          onSaved={() => {
            if (isOnboarding) {
              navigate("/for-you", { replace: true });
            }
          }}
        />
      </main>

      <Footer />
    </div>
  );
}
