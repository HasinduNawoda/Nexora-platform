import { Link, useNavigate } from "react-router-dom";
import type { Article, CategoryFilter } from "../types";
import { useCategories } from "../lib/categories";
import { logoutSession, useAuthSession } from "../lib/auth";
import SearchBar from "./SearchBar";
import Logo from "./Logo";

interface HeaderProps {
  activeCategory: CategoryFilter;
  onCategoryChange: (category: CategoryFilter) => void;
  query: string;
  onQueryChange: (query: string) => void;
  articles: Article[];
  onSelectArticle: (article: Article) => void;
  /** Extra reset logic to run when the logo is clicked (e.g. clearing a search box), on top of the navigation to "/". Optional — the Link always navigates home regardless. */
  onLogoClick?: () => void;
}

export default function Header({
  activeCategory,
  onCategoryChange,
  query,
  onQueryChange,
  articles,
  onSelectArticle,
  onLogoClick,
}: HeaderProps) {
  const navigate = useNavigate();
  const { categories } = useCategories();
  const { session } = useAuthSession();
  const navTabs: CategoryFilter[] = ["All", ...categories.map((c) => c.name), "Uncategorized"];

  const handleSignOut = async () => {
    await logoutSession();
    navigate("/");
  };

  return (
    <header className="sticky top-0 z-20 border-b border-slate-200 bg-[#F7F8FA]/90 backdrop-blur">
      <div className="mx-auto flex max-w-6xl items-center justify-between gap-4 px-4 py-4 sm:px-6">
        <Logo onClick={onLogoClick} />

        <div className="hidden flex-1 justify-center px-4 md:flex">
          <SearchBar
            articles={articles}
            query={query}
            onQueryChange={onQueryChange}
            onSelectArticle={onSelectArticle}
            showShortcutHint
            className="max-w-xl"
          />
        </div>

        {session?.role === "USER" ? (
          <div className="flex shrink-0 items-center gap-2">
            <Link
              to="/for-you"
              className="rounded-md bg-[#3D5AFE] px-3 py-1.5 text-sm font-medium text-white transition-colors hover:bg-[#2f49e0]"
            >
              For You
            </Link>
            <Link
              to="/preferences"
              className="hidden rounded-md border border-slate-200 bg-white px-3 py-1.5 text-sm font-medium text-slate-700 transition-colors hover:border-slate-300 sm:inline-block"
            >
              Preferences
            </Link>
            <button
              type="button"
              onClick={() => void handleSignOut()}
              className="cursor-pointer rounded-md border border-slate-200 bg-white px-3 py-1.5 text-sm font-medium text-slate-600 transition-colors hover:bg-slate-100"
            >
              Sign out
            </button>
          </div>
        ) : session?.role === "ADMIN" ? (
          <div className="flex shrink-0 items-center gap-2">
            <button
              type="button"
              onClick={() => navigate("/admin")}
              className="cursor-pointer rounded-md bg-[#0B0F1A] px-3.5 py-1.5 text-sm font-medium text-white transition-colors hover:bg-[#1a2238] focus:outline-none focus:ring-2 focus:ring-[#3D5AFE]/40"
            >
              Admin
            </button>
            <button
              type="button"
              onClick={() => void handleSignOut()}
              className="cursor-pointer rounded-md border border-slate-200 bg-white px-3 py-1.5 text-sm font-medium text-slate-600 transition-colors hover:bg-slate-100"
            >
              Sign out
            </button>
          </div>
        ) : (
          <div className="flex shrink-0 items-center gap-2">
            <Link
              to="/login"
              className="rounded-md border border-slate-200 bg-white px-3 py-1.5 text-sm font-medium text-[#0B0F1A] transition-colors hover:border-slate-300"
            >
              Sign in
            </Link>
            <Link
              to="/register"
              className="rounded-md bg-[#0B0F1A] px-3.5 py-1.5 text-sm font-medium text-white transition-colors hover:bg-[#1a2238] focus:outline-none focus:ring-2 focus:ring-[#3D5AFE]/40"
            >
              Get started
            </Link>
          </div>
        )}
      </div>

      <div className="px-4 pb-3 md:hidden sm:px-6">
        <SearchBar
          articles={articles}
          query={query}
          onQueryChange={onQueryChange}
          onSelectArticle={onSelectArticle}
        />
      </div>

      <nav
        aria-label="Categories"
        className="mx-auto flex max-w-6xl gap-1 overflow-x-auto px-4 pb-3 sm:px-6"
      >
        {navTabs.map((cat) => (
          <button
            key={cat}
            type="button"
            aria-pressed={activeCategory === cat}
            onClick={() => onCategoryChange(cat)}
            className={`cursor-pointer whitespace-nowrap rounded-full px-3 py-1 font-mono text-xs font-medium uppercase tracking-wide transition-colors focus:outline-none focus:ring-2 focus:ring-[#3D5AFE]/40 ${
              activeCategory === cat
                ? "bg-[#0B0F1A] text-white"
                : "text-slate-500 hover:bg-slate-100"
            }`}
          >
            {cat}
          </button>
        ))}
      </nav>
    </header>
  );
}
