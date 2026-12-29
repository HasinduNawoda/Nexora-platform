import { useCallback, useEffect, useState } from "react";
import AdminLayout from "../../components/admin/AdminLayout";
import { api } from "../../lib/api";

interface AdminUserSummary {
  id: number;
  username: string;
  email: string | null;
  avatarUrl: string | null;
  followed: boolean;
  createdAt: string | null;
  lastLoginAt: string | null;
}

interface AdminUsersPageResponse {
  items: AdminUserSummary[];
  page: number;
  totalPages: number;
  totalElements: number;
}

const PAGE_SIZE = 20;

function formatDateTime(value: string | null): string {
  if (!value) return "—";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString(undefined, {
    year: "numeric",
    month: "short",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  });
}

export default function RegisteredUsers() {
  const [query, setQuery] = useState("");
  const [debouncedQuery, setDebouncedQuery] = useState("");
  const [page, setPage] = useState(0);
  const [data, setData] = useState<AdminUsersPageResponse>({
    items: [],
    page: 0,
    totalPages: 0,
    totalElements: 0,
  });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setPage(0);
      setDebouncedQuery(query.trim());
    }, 250);
    return () => window.clearTimeout(timer);
  }, [query]);

  const loadUsers = useCallback(async (targetPage: number, search: string) => {
    setLoading(true);
    setError(null);
    try {
      const params = new URLSearchParams({
        page: String(targetPage),
        size: String(PAGE_SIZE),
      });
      if (search) {
        params.set("q", search);
      }
      const res = await api.get<AdminUsersPageResponse>(`/admin/users?${params.toString()}`);
      setData(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to load registered users.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadUsers(page, debouncedQuery);
  }, [page, debouncedQuery, loadUsers]);

  return (
    <AdminLayout
      title="Registered Users"
      actions={
        <div className="flex items-center gap-3">
          <span className="rounded-full bg-zinc-100 px-3 py-1 font-mono text-xs font-medium text-zinc-600">
            {data.totalElements} {data.totalElements === 1 ? "user" : "users"}
          </span>
          <button
            onClick={() => loadUsers(page, debouncedQuery)}
            disabled={loading}
            className="flex items-center gap-1.5 rounded-md border border-zinc-300 bg-white px-3 py-1.5 text-sm font-medium text-zinc-700 hover:bg-zinc-50 disabled:opacity-50 transition-colors"
          >
            <svg className={`h-4 w-4 ${loading ? "animate-spin" : ""}`} fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path
                strokeLinecap="round"
                strokeLinejoin="round"
                strokeWidth={1.75}
                d="M4 4v5h.582m15.356 2A8.001 8.001 0 004.582 9m0 0H9m11 11v-5h-.581m0 0a8.003 8.003 0 01-15.357-2m15.357 2H15"
              />
            </svg>
            Refresh
          </button>
        </div>
      }
    >
      {/* Toolbar */}
      <div className="mb-5 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <div className="relative w-full max-w-sm">
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Search by username or email…"
            className="w-full rounded-md border border-zinc-300 bg-white px-3 py-2 pl-8 font-mono text-sm text-zinc-700 placeholder:text-zinc-400 outline-none transition focus:border-indigo-500 focus:ring-2 focus:ring-indigo-500/20"
          />
          <svg className="absolute left-2.5 top-2.5 h-3.5 w-3.5 text-zinc-400" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M21 21l-4.35-4.35M17 10a7 7 0 11-14 0 7 7 0 0114 0z" />
          </svg>
        </div>
      </div>

      {error && (
        <div className="mb-4 flex items-center justify-between rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">
          <span>{error}</span>
          <button
            onClick={() => loadUsers(page, debouncedQuery)}
            className="font-mono text-xs font-semibold underline hover:text-red-900"
          >
            Retry
          </button>
        </div>
      )}

      {/* Table */}
      <div className="overflow-hidden rounded-xl border border-zinc-200 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="w-full">
            <thead>
              <tr className="border-b border-zinc-100 bg-zinc-50">
                <th className="px-5 py-3 text-left font-mono text-[11px] uppercase tracking-widest text-zinc-400">User</th>
                <th className="hidden px-4 py-3 text-left font-mono text-[11px] uppercase tracking-widest text-zinc-400 sm:table-cell">Email</th>
                <th className="px-4 py-3 text-left font-mono text-[11px] uppercase tracking-widest text-zinc-400">Followed</th>
                <th className="hidden px-4 py-3 text-left font-mono text-[11px] uppercase tracking-widest text-zinc-400 md:table-cell">Joined</th>
                <th className="px-5 py-3 text-right font-mono text-[11px] uppercase tracking-widest text-zinc-400">Last Login</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-zinc-100">
              {loading && data.items.length === 0 ? (
                <tr>
                  <td colSpan={5} className="py-16 text-center font-mono text-sm text-zinc-400">
                    Loading registered users…
                  </td>
                </tr>
              ) : data.items.length === 0 ? (
                <tr>
                  <td colSpan={5} className="py-16 text-center font-mono text-sm text-zinc-400">
                    No registered users found.
                  </td>
                </tr>
              ) : (
                data.items.map((user) => (
                  <tr key={user.id} className="hover:bg-zinc-50 transition-colors">
                    <td className="px-5 py-4">
                      <div className="flex items-center gap-3">
                        {user.avatarUrl ? (
                          <img
                            src={user.avatarUrl}
                            alt={user.username}
                            className="h-8 w-8 rounded-full border border-zinc-200 object-cover"
                          />
                        ) : (
                          <div className="flex h-8 w-8 items-center justify-center rounded-full bg-indigo-50 font-mono text-xs font-semibold uppercase text-indigo-600 ring-1 ring-indigo-100">
                            {user.username.slice(0, 1)}
                          </div>
                        )}
                        <div>
                          <p className="text-sm font-medium text-zinc-900">{user.username}</p>
                          <p className="font-mono text-[11px] text-zinc-400">ID #{user.id}</p>
                        </div>
                      </div>
                    </td>
                    <td className="hidden px-4 py-4 sm:table-cell">
                      <span className={`font-mono text-xs ${user.email ? "text-zinc-600" : "text-zinc-400"}`}>
                        {user.email || "—"}
                      </span>
                    </td>
                    <td className="px-4 py-4">
                      {user.followed ? (
                        <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 px-2.5 py-0.5 font-mono text-[11px] font-semibold text-emerald-700 ring-1 ring-emerald-200">
                          ✓ Followed
                        </span>
                      ) : (
                        <span className="inline-flex items-center rounded-full bg-zinc-100 px-2.5 py-0.5 font-mono text-[11px] text-zinc-500">
                          No
                        </span>
                      )}
                    </td>
                    <td className="hidden px-4 py-4 md:table-cell">
                      <span className="font-mono text-xs text-zinc-500">
                        {formatDateTime(user.createdAt)}
                      </span>
                    </td>
                    <td className="px-5 py-4 text-right">
                      <span className={`font-mono text-xs ${user.lastLoginAt ? "text-zinc-600" : "text-zinc-400"}`}>
                        {user.lastLoginAt ? formatDateTime(user.lastLoginAt) : "Never"}
                      </span>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>

        {/* Pagination */}
        {data.totalPages > 1 && (
          <div className="flex items-center justify-between border-t border-zinc-100 bg-zinc-50/60 px-5 py-3">
            <span className="font-mono text-xs text-zinc-500">
              Page {data.page + 1} of {data.totalPages}
            </span>
            <div className="flex items-center gap-2">
              <button
                onClick={() => setPage((p) => Math.max(0, p - 1))}
                disabled={page === 0 || loading}
                className="rounded-md border border-zinc-300 bg-white px-3 py-1 font-mono text-xs font-medium text-zinc-700 hover:bg-zinc-50 disabled:opacity-40 transition-colors"
              >
                Previous
              </button>
              <button
                onClick={() => setPage((p) => (p + 1 < data.totalPages ? p + 1 : p))}
                disabled={page + 1 >= data.totalPages || loading}
                className="rounded-md border border-zinc-300 bg-white px-3 py-1 font-mono text-xs font-medium text-zinc-700 hover:bg-zinc-50 disabled:opacity-40 transition-colors"
              >
                Next
              </button>
            </div>
          </div>
        )}
      </div>
    </AdminLayout>
  );
}
