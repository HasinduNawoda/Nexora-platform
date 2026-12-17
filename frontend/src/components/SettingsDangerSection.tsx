import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { setSessionHint } from "../lib/api";
import { refreshAuthSession } from "../lib/auth";
import { fetchArticles } from "../lib/store";
import { deleteUserAccount } from "../lib/userApi";

function extractError(err: unknown): string {
  if (err instanceof Error && err.message) {
    try {
      const parsed = JSON.parse(err.message) as Record<string, string>;
      return parsed.error || parsed.message || Object.values(parsed)[0] || "Could not delete account.";
    } catch {
      return err.message;
    }
  }
  return "Could not delete account.";
}

export default function SettingsDangerSection({ username }: { username: string }) {
  const navigate = useNavigate();
  const [password, setPassword] = useState("");
  const [confirmed, setConfirmed] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleDelete = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!confirmed || !password || deleting) return;

    setDeleting(true);
    setError(null);
    try {
      await deleteUserAccount(password);
      setSessionHint(false);
      await refreshAuthSession(true);
      void fetchArticles();
      navigate("/", { replace: true });
    } catch (err) {
      setError(extractError(err));
      setDeleting(false);
    }
  };

  return (
    <form
      onSubmit={handleDelete}
      className="rounded-xl border border-rose-200 bg-rose-50/50 p-6 shadow-sm"
    >
      <h3 className="font-display text-base font-semibold text-rose-800">
        Delete account (@{username})
      </h3>
      <p className="mt-1 text-sm text-rose-700/90">
        This permanently removes your profile, preferences, reading history, likes, bookmarks, and posted comments. This action cannot be undone.
      </p>

      <div className="mt-5 space-y-4">
        <div>
          <label
            htmlFor="delete-account-password"
            className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-rose-800"
          >
            Confirm with your current password
          </label>
          <input
            id="delete-account-password"
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            placeholder="Enter your password"
            className="w-full rounded-md border border-rose-200 bg-white px-3 py-2 text-sm text-[#0B0F1A] outline-none transition focus:border-rose-400 focus:ring-2 focus:ring-rose-200"
          />
        </div>

        <label className="flex cursor-pointer items-start gap-2.5 text-sm text-rose-800">
          <input
            type="checkbox"
            checked={confirmed}
            onChange={(e) => setConfirmed(e.target.checked)}
            className="mt-1 h-4 w-4 rounded border-rose-300 text-rose-600 focus:ring-rose-500"
          />
          <span>
            I understand that deleting my account is permanent and cannot be recovered.
          </span>
        </label>
      </div>

      {error && (
        <div className="mt-4 rounded-md bg-white px-4 py-3 text-sm text-rose-700 ring-1 ring-rose-300">
          {error}
        </div>
      )}

      <div className="mt-5 flex justify-end">
        <button
          type="submit"
          disabled={!confirmed || !password || deleting}
          className="cursor-pointer rounded-md bg-rose-600 px-5 py-2 text-sm font-semibold text-white transition hover:bg-rose-700 disabled:cursor-not-allowed disabled:opacity-50"
        >
          {deleting ? "Deleting account…" : "Delete my account"}
        </button>
      </div>
    </form>
  );
}
