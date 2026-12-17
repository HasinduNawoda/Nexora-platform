import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import Logo from "../components/Logo";
import { registerReader } from "../lib/auth";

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
  return "Could not create account. Please try again.";
}

export default function UserRegister() {
  const navigate = useNavigate();
  const [username, setUsername] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [website, setWebsite] = useState("");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError("");

    const trimmedUser = username.trim();
    if (!/^[A-Za-z0-9_.-]{3,32}$/.test(trimmedUser)) {
      setError("Username must be 3–32 characters (letters, numbers, ., _, -).");
      return;
    }
    if (password.length < 8 || password.length > 72) {
      setError("Password must be between 8 and 72 characters.");
      return;
    }
    if (password !== confirmPassword) {
      setError("Passwords do not match.");
      return;
    }

    setLoading(true);
    try {
      await registerReader(trimmedUser, password, website, email);
      navigate("/preferences?onboarding=1", { replace: true });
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
          <p className="font-mono text-xs text-slate-500">Build your personal signal feed</p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-8 shadow-sm">
          <h1 className="mb-1 font-display text-xl font-bold text-[#0B0F1A]">Create account</h1>
          <p className="mb-6 text-sm text-slate-500">
            Tell Nexora what you care about to get tailored AI &amp; tech stories.
          </p>

          <form onSubmit={handleSubmit} className="space-y-4">
            {/* Hidden honeypot trap */}
            <div
              aria-hidden="true"
              className="pointer-events-none fixed -left-[9999px] -top-[9999px] h-0 w-0 overflow-hidden opacity-0"
            >
              <label htmlFor="reader-register-website">Website</label>
              <input
                id="reader-register-website"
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
                htmlFor="reg-username"
                className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
              >
                Username
              </label>
              <input
                id="reg-username"
                type="text"
                autoComplete="username"
                maxLength={32}
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                required
                placeholder="e.g. alex_dev"
                className="nexora-input w-full rounded-md px-3 py-2 text-sm text-[#0B0F1A]"
              />
              <p className="mt-1 font-mono text-[11px] text-slate-400">
                3–32 chars: letters, numbers, dot, underscore, hyphen
              </p>
            </div>

            <div>
              <label
                htmlFor="reg-email"
                className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
              >
                Email <span className="font-normal text-slate-400">(optional)</span>
              </label>
              <input
                id="reg-email"
                type="email"
                autoComplete="email"
                maxLength={120}
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="you@example.com"
                className="nexora-input w-full rounded-md px-3 py-2 text-sm text-[#0B0F1A]"
              />
            </div>

            <div>
              <label
                htmlFor="reg-password"
                className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
              >
                Password
              </label>
              <input
                id="reg-password"
                type="password"
                autoComplete="new-password"
                maxLength={72}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
                placeholder="At least 8 characters"
                className="nexora-input w-full rounded-md px-3 py-2 text-sm text-[#0B0F1A]"
              />
            </div>

            <div>
              <label
                htmlFor="reg-confirm"
                className="mb-1.5 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
              >
                Confirm password
              </label>
              <input
                id="reg-confirm"
                type="password"
                autoComplete="new-password"
                maxLength={72}
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                required
                placeholder="Repeat password"
                className="nexora-input w-full rounded-md px-3 py-2 text-sm text-[#0B0F1A]"
              />
            </div>

            {error && (
              <div className="rounded-md bg-red-50 px-3 py-2.5 text-sm text-red-700 ring-1 ring-red-200">
                {error}
              </div>
            )}

            <button
              type="submit"
              disabled={loading}
              className="nexora-btn flex w-full cursor-pointer items-center justify-center rounded-md px-4 py-2.5 text-sm font-semibold disabled:cursor-not-allowed disabled:opacity-60"
            >
              {loading ? "Creating account…" : "Create account"}
            </button>
          </form>

          <div className="mt-6 border-t border-slate-100 pt-4 text-center text-sm text-slate-500">
            Already have an account?{" "}
            <Link to="/login" className="nexora-text-gradient font-semibold hover:underline">
              Sign in
            </Link>
          </div>
        </div>

        <div className="mt-5 text-center font-mono text-xs text-slate-400">
          <Link to="/" className="hover:text-[#0B0F1A]">
            ← Back to public feed
          </Link>
        </div>
      </div>
    </div>
  );
}
