import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import Logo from "../components/Logo";
import { loginReader } from "../lib/auth";

function extractError(err: unknown): string {
  if (err instanceof Error && err.message) {
    try {
      const parsed = JSON.parse(err.message) as Record<string, string>;
      if (typeof parsed.error === "string" && parsed.error) return parsed.error;
      const first = Object.values(parsed)[0];
      if (typeof first === "string" && first) return first;
    } catch {
      return err.message;
    }
  }
  return "Invalid username or password.";
}

export default function UserLogin() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [website, setWebsite] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState(
    searchParams.get("expired") ? "Your session expired. Please sign in again." : ""
  );
  const [loading, setLoading] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError("");
    setLoading(true);
    try {
      await loginReader(username, password, website);
      const next = searchParams.get("next");
      navigate(next && next.startsWith("/") ? next : "/for-you", { replace: true });
    } catch (err) {
      setError(extractError(err));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-[#F7F8FA] px-4 py-12">
      <div className="w-full max-w-sm">
        <div className="mb-8 flex flex-col items-center gap-2">
          <Logo size="lg" />
          <p className="font-mono text-xs text-slate-500">Personalized AI &amp; Tech Signal</p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-8 shadow-sm">
          <h1 className="mb-1 font-display text-xl font-bold text-[#0B0F1A]">Reader sign in</h1>
          <p className="mb-6 text-sm text-slate-500">
            Access your personalized feed and saved stories.
          </p>

          <form onSubmit={handleSubmit} className="space-y-4">
            {/* Hidden honeypot trap for automated credential-stuffing bots */}
            <div
              aria-hidden="true"
              className="pointer-events-none fixed -left-[9999px] -top-[9999px] h-0 w-0 overflow-hidden opacity-0"
            >
              <label htmlFor="reader-login-website">Website</label>
              <input
                id="reader-login-website"
                name="website"
                type="text"
                tabIndex={-1}
                autoComplete="off"
                value={website}
                onChange={(e) => setWebsite(e.target.value)}
              />
            </div>

            <div>
              <label
                htmlFor="login-username"
                className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
              >
                Username
              </label>
              <input
                id="login-username"
                type="text"
                autoComplete="username"
                maxLength={32}
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                required
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm text-[#0B0F1A] outline-none transition focus:border-[#3D5AFE] focus:ring-2 focus:ring-[#3D5AFE]/20"
              />
            </div>

            <div>
              <label
                htmlFor="login-password"
                className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
              >
                Password
              </label>
              <div className="relative">
                <input
                  id="login-password"
                  type={showPassword ? "text" : "password"}
                  autoComplete="current-password"
                  maxLength={72}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  required
                  placeholder="••••••••"
                  className="w-full rounded-md border border-slate-300 px-3 py-2 pr-10 text-sm text-[#0B0F1A] outline-none transition focus:border-[#3D5AFE] focus:ring-2 focus:ring-[#3D5AFE]/20"
                />
                <button
                  type="button"
                  onClick={() => setShowPassword((s) => !s)}
                  aria-label={showPassword ? "Hide password" : "Show password"}
                  className="absolute right-2.5 top-2.5 text-slate-400 hover:text-slate-600"
                  tabIndex={-1}
                >
                  {showPassword ? "Hide" : "Show"}
                </button>
              </div>
            </div>

            {error && (
              <div className="rounded-md bg-red-50 px-3 py-2.5 text-sm text-red-700 ring-1 ring-red-200">
                {error}
              </div>
            )}

            <button
              type="submit"
              disabled={loading}
              className="flex w-full cursor-pointer items-center justify-center rounded-md bg-[#0B0F1A] px-4 py-2.5 text-sm font-semibold text-white transition hover:bg-[#1a2238] disabled:cursor-not-allowed disabled:opacity-60"
            >
              {loading ? "Signing in…" : "Sign in"}
            </button>
          </form>

          <div className="mt-6 border-t border-slate-100 pt-4 text-center text-sm text-slate-500">
            New to Nexora?{" "}
            <Link to="/register" className="font-medium text-[#3D5AFE] hover:underline">
              Create an account
            </Link>
          </div>
        </div>

        <div className="mt-5 flex items-center justify-between font-mono text-xs text-slate-400">
          <Link to="/" className="hover:text-[#0B0F1A]">
            ← Back to feed
          </Link>
          <Link to="/admin/login" className="hover:text-[#0B0F1A]">
            Editorial admin
          </Link>
        </div>
      </div>
    </div>
  );
}
