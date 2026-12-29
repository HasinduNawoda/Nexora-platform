import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import type { Article, CategoryFilter } from "../types";
import { useCategories } from "../lib/categories";
import { isSafeAvatarUrl, logoutSession, useAuthSession } from "../lib/auth";
import { useNewsletter } from "../lib/useNewsletter";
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
  showCategoryNav?: boolean;
}

export default function Header({
  activeCategory,
  onCategoryChange,
  query,
  onQueryChange,
  articles,
  onSelectArticle,
  onLogoClick,
  showCategoryNav = true,
}: HeaderProps) {
  const navigate = useNavigate();
  const { categories } = useCategories();
  const { session } = useAuthSession();
  const { openFollowModal, isFollowed } = useNewsletter();
  const [menuOpen, setMenuOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement>(null);

  const navTabs: CategoryFilter[] = ["All", ...categories.map((c) => c.name), "Uncategorized"];

  const avatarSrc =
    session?.avatarUrl && isSafeAvatarUrl(session.avatarUrl) ? session.avatarUrl : "/user-icon.png";

  useEffect(() => {
    if (!menuOpen) return;

    const handleOutside = (e: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(e.target as Node)) {
        setMenuOpen(false);
      }
    };
    const handleEsc = (e: KeyboardEvent) => {
      if (e.key === "Escape") setMenuOpen(false);
    };

    document.addEventListener("mousedown", handleOutside);
    document.addEventListener("keydown", handleEsc);
    return () => {
      document.removeEventListener("mousedown", handleOutside);
      document.removeEventListener("keydown", handleEsc);
    };
  }, [menuOpen]);

  const handleSignOut = async () => {
    setMenuOpen(false);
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

        {session ? (
          <div className="flex shrink-0 items-center gap-2.5">
            {session.role === "USER" && !isFollowed && (
              <button
                type="button"
                onClick={openFollowModal}
                className="hidden cursor-pointer items-center gap-1.5 rounded-xl border border-white/60 bg-gradient-to-r from-[#00A8FF]/[0.16] via-[#3D5AFE]/[0.12] to-[#7C3AED]/[0.18] px-3 py-1.5 text-xs font-semibold text-[#0B0F1A] shadow-xs ring-1 ring-[#3D5AFE]/25 backdrop-blur-md transition hover:brightness-95 sm:inline-flex"
              >
                Follow
              </button>
            )}
            {session.role === "USER" ? (
              <Link
                to="/for-you"
                className="nexora-btn rounded-md px-3.5 py-1.5 text-sm font-medium"
              >
                For You
              </Link>
            ) : (
              <button
                type="button"
                onClick={() => navigate("/admin")}
                className="nexora-btn cursor-pointer rounded-md px-3.5 py-1.5 text-sm font-medium"
              >
                Admin
              </button>
            )}

            {/* Upper-right User Profile Avatar + Dropdown */}
            <div className="relative" ref={menuRef}>
              <button
                type="button"
                onClick={() => setMenuOpen((prev) => !prev)}
                aria-expanded={menuOpen}
                aria-haspopup="menu"
                aria-label="Open profile menu"
                title={`@${session.role === "ADMIN" ? "admin" : session.username}`}
                className="flex h-9 w-9 cursor-pointer items-center justify-center overflow-hidden rounded-full bg-white shadow-sm transition-transform hover:scale-105 focus:outline-none"
              >
                <img
                  src={avatarSrc}
                  alt={`${session.role === "ADMIN" ? "admin" : session.username} profile`}
                  className="h-full w-full object-cover"
                />
              </button>

              {menuOpen && (
                <div
                  role="menu"
                  aria-label="Profile menu"
                  className="nexora-border-card absolute right-0 mt-2.5 w-64 overflow-hidden rounded-xl py-1.5 shadow-xl"
                >
                  {/* Non-clickable user identity block */}
                  <div className="flex cursor-default select-text items-center gap-3 border-b border-slate-100 px-4 py-3">
                    <div className="h-9 w-9 shrink-0 overflow-hidden rounded-full bg-white">
                      <img
                        src={avatarSrc}
                        alt={`${session.role === "ADMIN" ? "admin" : session.username} avatar`}
                        className="h-full w-full object-cover"
                      />
                    </div>
                    <div className="min-w-0">
                      <p className="truncate font-display text-sm font-semibold text-[#0B0F1A]">
                        @{session.role === "ADMIN" ? "admin" : session.username}
                      </p>
                      <p className="truncate text-xs text-slate-500">
                        {session.role === "ADMIN"
                          ? "Administrator"
                          : session.email || "No email added"}
                      </p>
                    </div>
                  </div>

                  {session.role === "USER" ? (
                    <>
                      <div className="py-1">
                        <Link
                          to="/for-you?tab=bookmarks"
                          role="menuitem"
                          onClick={() => setMenuOpen(false)}
                          className="flex items-center gap-2.5 px-4 py-2 text-sm text-slate-700 transition-colors hover:bg-slate-50 hover:text-[#0B0F1A]"
                        >
                          <svg className="h-4 w-4 text-slate-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8">
                            <path strokeLinecap="round" strokeLinejoin="round" d="M6 4h12a1 1 0 0 1 1 1v15l-7-4-7 4V5a1 1 0 0 1 1-1Z" />
                          </svg>
                          Saved Stories
                        </Link>
                        <Link
                          to="/history"
                          role="menuitem"
                          onClick={() => setMenuOpen(false)}
                          className="flex items-center gap-2.5 px-4 py-2 text-sm text-slate-700 transition-colors hover:bg-slate-50 hover:text-[#0B0F1A]"
                        >
                          <svg className="h-4 w-4 text-slate-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8">
                            <path strokeLinecap="round" strokeLinejoin="round" d="M12 8v4l3 2m6-2a9 9 0 1 1-3.2-6.9M21 3v5h-5" />
                          </svg>
                          Reading History
                        </Link>
                      </div>

                      <div className="my-1 border-t border-slate-200" />

                      <div className="py-1">
                        <Link
                          to="/settings"
                          role="menuitem"
                          onClick={() => setMenuOpen(false)}
                          className="flex items-center gap-2.5 px-4 py-2 text-sm text-slate-700 transition-colors hover:bg-slate-50 hover:text-[#0B0F1A]"
                        >
                          <svg className="h-4 w-4 text-slate-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8">
                            <path strokeLinecap="round" strokeLinejoin="round" d="M12 15.5a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7Z" />
                            <path strokeLinecap="round" strokeLinejoin="round" d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09a1.65 1.65 0 0 0-1-1.51 1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09a1.65 1.65 0 0 0 1.51-1 1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33h.08a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82v.08a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1Z" />
                          </svg>
                          Settings
                        </Link>
                        <button
                          type="button"
                          role="menuitem"
                          onClick={() => void handleSignOut()}
                          className="flex w-full cursor-pointer items-center gap-2.5 px-4 py-2 text-left text-sm text-rose-600 transition-colors hover:bg-rose-50"
                        >
                          <svg className="h-4 w-4 text-rose-500" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8">
                            <path strokeLinecap="round" strokeLinejoin="round" d="M16 17l5-5-5-5M21 12H9M13 4H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h7" />
                          </svg>
                          Sign Out
                        </button>
                      </div>
                    </>
                  ) : (
                    <>
                      <div className="py-1">
                        <Link
                          to="/admin"
                          role="menuitem"
                          onClick={() => setMenuOpen(false)}
                          className="flex items-center gap-2.5 px-4 py-2 text-sm text-slate-700 transition-colors hover:bg-slate-50 hover:text-[#0B0F1A]"
                        >
                          Admin Dashboard
                        </Link>
                      </div>
                      <div className="my-1 border-t border-slate-200" />
                      <div className="py-1">
                        <button
                          type="button"
                          role="menuitem"
                          onClick={() => void handleSignOut()}
                          className="flex w-full cursor-pointer items-center gap-2.5 px-4 py-2 text-left text-sm text-rose-600 transition-colors hover:bg-rose-50"
                        >
                          Sign Out
                        </button>
                      </div>
                    </>
                  )}
                </div>
              )}
            </div>
          </div>
        ) : (
          <div className="flex shrink-0 items-center gap-2">
            {!isFollowed && (
              <button
                type="button"
                onClick={openFollowModal}
                className="cursor-pointer rounded-xl border border-white/60 bg-gradient-to-r from-[#00A8FF]/[0.16] via-[#3D5AFE]/[0.12] to-[#7C3AED]/[0.18] px-3 py-1.5 text-xs font-semibold text-[#0B0F1A] shadow-xs ring-1 ring-[#3D5AFE]/25 backdrop-blur-md transition hover:brightness-95"
              >
                Follow
              </button>
            )}
            <Link
              to="/login"
              className="nexora-border-pill rounded-md px-3 py-1.5 text-sm font-medium text-[#0B0F1A]"
            >
              Sign in
            </Link>
            <Link
              to="/register"
              className="nexora-btn rounded-md px-3.5 py-1.5 text-sm font-medium"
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

      {showCategoryNav && (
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
              className={`cursor-pointer whitespace-nowrap rounded-full px-3 py-1 font-mono text-xs font-medium uppercase tracking-wide transition-colors focus:outline-none focus:ring-2 focus:ring-[#7C3AED]/35 ${
                activeCategory === cat
                  ? "nexora-btn"
                  : "text-slate-500 hover:bg-slate-100"
              }`}
            >
              {cat}
            </button>
          ))}
        </nav>
      )}
    </header>
  );
}
