interface PaginationProps {
  currentPage: number;
  totalPages: number;
  onPageChange: (page: number) => void;
}

type PageToken = number | "ellipsis-left" | "ellipsis-right";

function buildPageTokens(currentPage: number, totalPages: number): PageToken[] {
  if (totalPages <= 7) {
    return Array.from({ length: totalPages }, (_, idx) => idx + 1);
  }

  const tokens: PageToken[] = [1];
  const windowStart = Math.max(2, currentPage - 1);
  const windowEnd = Math.min(totalPages - 1, currentPage + 1);

  if (windowStart > 2) {
    tokens.push("ellipsis-left");
  }

  for (let page = windowStart; page <= windowEnd; page++) {
    tokens.push(page);
  }

  if (windowEnd < totalPages - 1) {
    tokens.push("ellipsis-right");
  }

  tokens.push(totalPages);
  return tokens;
}

export default function Pagination({ currentPage, totalPages, onPageChange }: PaginationProps) {
  if (totalPages <= 1) {
    return null;
  }

  const tokens = buildPageTokens(currentPage, totalPages);
  const isFirst = currentPage <= 1;
  const isLast = currentPage >= totalPages;

  return (
    <nav
      aria-label="Article pagination"
      className="mt-8 flex flex-wrap items-center justify-center gap-2.5 sm:gap-3"
    >
      <button
        type="button"
        onClick={() => onPageChange(currentPage - 1)}
        disabled={isFirst}
        aria-label="Previous page"
        className={`inline-flex items-center gap-1.5 rounded-full px-4 py-2 font-mono text-xs font-semibold transition-all ${
          isFirst
            ? "cursor-not-allowed border border-slate-200 bg-slate-100 text-slate-400"
            : "nexora-btn cursor-pointer"
        }`}
      >
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-3.5 w-3.5" aria-hidden="true">
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2.2} d="M15 19l-7-7 7-7" />
        </svg>
        <span>Previous</span>
      </button>

      <div className="flex items-center gap-1 rounded-full border border-slate-200 bg-white px-2 py-1 shadow-sm">
        {tokens.map((token) => {
          if (token === "ellipsis-left" || token === "ellipsis-right") {
            return (
              <span
                key={token}
                aria-hidden="true"
                className="px-1.5 font-mono text-xs text-slate-400 select-none"
              >
                …
              </span>
            );
          }

          const isActive = token === currentPage;
          return (
            <button
              key={token}
              type="button"
              onClick={() => onPageChange(token)}
              aria-label={`Page ${token}`}
              aria-current={isActive ? "page" : undefined}
              className={`inline-flex h-8 min-w-[2rem] cursor-pointer items-center justify-center rounded-full px-2.5 font-mono text-xs transition-all ${
                isActive
                  ? "bg-gradient-to-br from-[#00A8FF]/15 via-[#3D5AFE]/15 to-[#7C3AED]/15 font-bold text-[#3D5AFE] ring-1 ring-[#3D5AFE]/30"
                  : "font-medium text-slate-600 hover:bg-slate-100 hover:text-[#0B0F1A]"
              }`}
            >
              {token}
            </button>
          );
        })}
      </div>

      <button
        type="button"
        onClick={() => onPageChange(currentPage + 1)}
        disabled={isLast}
        aria-label="Next page"
        className={`inline-flex items-center gap-1.5 rounded-full px-4 py-2 font-mono text-xs font-semibold transition-all ${
          isLast
            ? "cursor-not-allowed border border-slate-200 bg-slate-100 text-slate-400"
            : "nexora-btn cursor-pointer"
        }`}
      >
        <span>Next</span>
        <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-3.5 w-3.5" aria-hidden="true">
          <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2.2} d="M9 5l7 7-7 7" />
        </svg>
      </button>
    </nav>
  );
}
