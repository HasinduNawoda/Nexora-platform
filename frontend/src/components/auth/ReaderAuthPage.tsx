import { useEffect, useState } from "react";
import { useLocation, useNavigate, useSearchParams } from "react-router-dom";
import Logo from "../Logo";
import { loginReader, registerReader } from "../../lib/auth";
import styles from "./ReaderAuthPage.module.css";

function extractAuthError(err: unknown, fallback: string): string {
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
  return fallback;
}

export default function ReaderAuthPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();

  const [isSignUp, setIsSignUp] = useState(() => location.pathname === "/register");

  // Sync mode when browser history or external Links navigate between /login and /register
  useEffect(() => {
    setIsSignUp(location.pathname === "/register");
  }, [location.pathname]);

  useEffect(() => {
    document.title = isSignUp ? "Create Account — Nexora" : "Sign In — Nexora";
  }, [isSignUp]);

  // Sign In state
  const [signInUsername, setSignInUsername] = useState("");
  const [signInPassword, setSignInPassword] = useState("");
  const [signInWebsite, setSignInWebsite] = useState("");
  const [showSignInPassword, setShowSignInPassword] = useState(false);
  const [signInError, setSignInError] = useState(
    searchParams.get("expired") ? "Your session expired. Please sign in again." : ""
  );
  const [signInLoading, setSignInLoading] = useState(false);

  // Sign Up state
  const [signUpUsername, setSignUpUsername] = useState("");
  const [signUpEmail, setSignUpEmail] = useState("");
  const [signUpNewsletterOptIn, setSignUpNewsletterOptIn] = useState(false);
  const [signUpPassword, setSignUpPassword] = useState("");
  const [signUpConfirm, setSignUpConfirm] = useState("");
  const [signUpWebsite, setSignUpWebsite] = useState("");
  const [showSignUpPassword, setShowSignUpPassword] = useState(false);
  const [signUpError, setSignUpError] = useState("");
  const [signUpLoading, setSignUpLoading] = useState(false);

  const switchMode = (signup: boolean) => {
    if (signup === isSignUp) return;
    setSignInError("");
    setSignUpError("");
    setIsSignUp(signup);
    navigate(signup ? "/register" : "/login", { replace: true });
  };

  const handleSignIn = async (e: React.FormEvent) => {
    e.preventDefault();
    setSignInError("");
    if (!signInUsername.trim() || !signInPassword) {
      setSignInError("Username and password are required.");
      return;
    }

    setSignInLoading(true);
    try {
      await loginReader(signInUsername, signInPassword, signInWebsite);
      const next = searchParams.get("next");
      const safeNext =
        next && next.startsWith("/") && !next.startsWith("//") && !next.startsWith("/\\")
          ? next
          : "/for-you";
      navigate(safeNext, { replace: true });
    } catch (err) {
      setSignInError(extractAuthError(err, "Invalid username or password."));
    } finally {
      setSignInLoading(false);
    }
  };

  const handleSignUp = async (e: React.FormEvent) => {
    e.preventDefault();
    setSignUpError("");

    const trimmedUser = signUpUsername.trim();
    if (!/^[A-Za-z0-9_.-]{3,32}$/.test(trimmedUser)) {
      setSignUpError("Username must be 3–32 characters (letters, numbers, ., _, -).");
      return;
    }
    if (signUpPassword.length < 8 || signUpPassword.length > 72) {
      setSignUpError("Password must be between 8 and 72 characters.");
      return;
    }
    if (signUpPassword !== signUpConfirm) {
      setSignUpError("Passwords do not match.");
      return;
    }
    if (signUpNewsletterOptIn && !signUpEmail.trim()) {
      setSignUpError("Please enter your email address to receive daily news updates.");
      return;
    }

    setSignUpLoading(true);
    try {
      await registerReader(trimmedUser, signUpPassword, signUpWebsite, signUpEmail, signUpNewsletterOptIn);
      navigate("/preferences?onboarding=1", { replace: true });
    } catch (err) {
      setSignUpError(extractAuthError(err, "Could not create account. Please try again."));
    } finally {
      setSignUpLoading(false);
    }
  };

  return (
    <div className={styles.page}>
      <div className="mb-4 flex flex-col items-center gap-1.5">
        <Logo size="lg" />
        <p className="font-mono text-xs text-slate-500">Personalized AI &amp; Tech Signal</p>
      </div>

      <div className={`${styles.cont} ${isSignUp ? styles.sSignup : ""}`}>
        {/* Mobile/tablet mode tabs (desktop uses the animated sliding side panel) */}
        <div className={styles.mobileTabs} role="tablist" aria-label="Authentication mode">
          <button
            type="button"
            role="tab"
            aria-selected={!isSignUp}
            onClick={() => switchMode(false)}
            className={`cursor-pointer rounded-lg py-2 font-mono text-xs font-semibold transition-all ${
              !isSignUp ? "nexora-btn" : "bg-slate-100 text-slate-600 hover:bg-slate-200/70"
            }`}
          >
            Sign in
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={isSignUp}
            onClick={() => switchMode(true)}
            className={`cursor-pointer rounded-lg py-2 font-mono text-xs font-semibold transition-all ${
              isSignUp ? "nexora-btn" : "bg-slate-100 text-slate-600 hover:bg-slate-200/70"
            }`}
          >
            Create account
          </button>
        </div>

        {/* Left Panel: Sign In Form */}
        <div
          className={`${styles.form} ${styles.signIn}`}
          aria-hidden={isSignUp}
          inert={isSignUp || undefined}
        >
          <div className={styles.formInner}>
            <h1 className="mb-1 font-display text-2xl font-bold text-[#0B0F1A]">
              Reader <span className="nexora-text-gradient">sign in</span>
            </h1>
            <p className="mb-4 text-sm text-slate-500">
              Access your personalized feed and saved stories.
            </p>

            <form onSubmit={handleSignIn} noValidate className="space-y-3.5">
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
                  value={signInWebsite}
                  onChange={(e) => setSignInWebsite(e.target.value)}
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
                  value={signInUsername}
                  onChange={(e) => setSignInUsername(e.target.value)}
                  required
                  className="nexora-input w-full rounded-md px-3 py-1.5 text-sm text-[#0B0F1A]"
                />
              </div>

              <div>
                <label
                  htmlFor="login-password"
                  className="mb-1 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                >
                  Password
                </label>
                <div className="relative">
                  <input
                    id="login-password"
                    type={showSignInPassword ? "text" : "password"}
                    autoComplete="current-password"
                    maxLength={72}
                    value={signInPassword}
                    onChange={(e) => setSignInPassword(e.target.value)}
                    required
                    placeholder="••••••••"
                    className="nexora-input w-full rounded-md px-3 py-1.5 pr-14 text-sm text-[#0B0F1A]"
                  />
                  <button
                    type="button"
                    onClick={() => setShowSignInPassword((s) => !s)}
                    aria-label={showSignInPassword ? "Hide password" : "Show password"}
                    className="absolute right-2.5 top-1.5 cursor-pointer font-mono text-xs text-slate-400 hover:text-slate-600"
                    tabIndex={-1}
                  >
                    {showSignInPassword ? "Hide" : "Show"}
                  </button>
                </div>
              </div>

              {signInError && (
                <div className="rounded-md bg-red-50 px-3 py-2.5 text-sm text-red-700 ring-1 ring-red-200">
                  {signInError}
                </div>
              )}

              <button
                type="submit"
                disabled={signInLoading}
                className="nexora-btn flex w-full cursor-pointer items-center justify-center rounded-full px-4 py-2.5 text-sm font-semibold disabled:cursor-not-allowed disabled:opacity-60"
              >
                {signInLoading ? "Signing in…" : "Sign in"}
              </button>
            </form>
          </div>
        </div>

        {/* Sliding Sub-Container: Side Toggle Panel + Sign Up Form */}
        <div className={styles.subCont}>
          <div className={styles.img}>
            <div className={styles.imgTextSlot}>
              <div className={`${styles.imgText} ${styles.mUp}`}>
                <h2 className="mb-2 font-display text-xl font-bold text-white">New to Nexora?</h2>
                <p className="text-xs leading-relaxed text-white/90">
                  Create an account for tailored AI &amp; tech coverage, saved stories, and threaded discussions.
                </p>
              </div>
              <div className={`${styles.imgText} ${styles.mIn}`}>
                <h2 className="mb-2 font-display text-xl font-bold text-white">Already a reader?</h2>
                <p className="text-xs leading-relaxed text-white/90">
                  Sign in to access your personalized signal feed, reading history, and bookmarks.
                </p>
              </div>
            </div>

            <button
              type="button"
              className={styles.imgBtn}
              onClick={() => switchMode(!isSignUp)}
              aria-label={isSignUp ? "Switch to sign in" : "Switch to create account"}
            >
              <span className={styles.mUp}>Sign up</span>
              <span className={styles.mIn}>Sign in</span>
            </button>
          </div>

          <div
            className={`${styles.form} ${styles.signUp}`}
            aria-hidden={!isSignUp}
            inert={!isSignUp || undefined}
          >
            <div className={styles.formInner}>
              <h1 className="mb-0.5 font-display text-2xl font-bold text-[#0B0F1A]">
                Create <span className="nexora-text-gradient">account</span>
              </h1>
              <p className="mb-3.5 text-sm text-slate-500">
                Tell Nexora what you care about to get tailored stories.
              </p>

              <form onSubmit={handleSignUp} noValidate className="space-y-2.5">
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
                    value={signUpWebsite}
                    onChange={(e) => setSignUpWebsite(e.target.value)}
                  />
                </div>

                <div>
                  <label
                    htmlFor="reg-username"
                    className="mb-1 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                  >
                    Username
                  </label>
                  <input
                    id="reg-username"
                    type="text"
                    autoComplete="username"
                    maxLength={32}
                    value={signUpUsername}
                    onChange={(e) => setSignUpUsername(e.target.value)}
                    required
                    placeholder="e.g. alex_dev"
                    className="nexora-input w-full rounded-md px-3 py-1.5 text-sm text-[#0B0F1A]"
                  />
                  <p className="mt-0.5 font-mono text-[10.5px] text-slate-400">
                    3–32 chars: letters, numbers, dot, underscore, hyphen
                  </p>
                </div>

                <div>
                  <label
                    htmlFor="reg-email"
                    className="mb-1 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                  >
                    Email{" "}
                    <span className="font-normal text-slate-400">
                      {signUpNewsletterOptIn ? "(required for updates)" : "(optional)"}
                    </span>
                  </label>
                  <input
                    id="reg-email"
                    type="email"
                    autoComplete="email"
                    maxLength={120}
                    required={signUpNewsletterOptIn}
                    value={signUpEmail}
                    onChange={(e) => setSignUpEmail(e.target.value)}
                    placeholder="you@example.com"
                    className="nexora-input w-full rounded-md px-3 py-1.5 text-sm text-[#0B0F1A]"
                  />
                </div>

                <div>
                  <label
                    htmlFor="reg-password"
                    className="mb-1 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                  >
                    Password
                  </label>
                  <div className="relative">
                    <input
                      id="reg-password"
                      type={showSignUpPassword ? "text" : "password"}
                      autoComplete="new-password"
                      maxLength={72}
                      value={signUpPassword}
                      onChange={(e) => setSignUpPassword(e.target.value)}
                      required
                      placeholder="At least 8 characters"
                      className="nexora-input w-full rounded-md px-3 py-1.5 pr-14 text-sm text-[#0B0F1A]"
                    />
                    <button
                      type="button"
                      onClick={() => setShowSignUpPassword((s) => !s)}
                      aria-label={showSignUpPassword ? "Hide password" : "Show password"}
                      className="absolute right-2.5 top-1.5 cursor-pointer font-mono text-xs text-slate-400 hover:text-slate-600"
                      tabIndex={-1}
                    >
                      {showSignUpPassword ? "Hide" : "Show"}
                    </button>
                  </div>
                </div>

                <div>
                  <label
                    htmlFor="reg-confirm"
                    className="mb-1 block font-mono text-xs font-medium uppercase tracking-wide text-slate-600"
                  >
                    Confirm password
                  </label>
                  <input
                    id="reg-confirm"
                    type={showSignUpPassword ? "text" : "password"}
                    autoComplete="new-password"
                    maxLength={72}
                    value={signUpConfirm}
                    onChange={(e) => setSignUpConfirm(e.target.value)}
                    required
                    placeholder="Repeat password"
                    className="nexora-input w-full rounded-md px-3 py-1.5 text-sm text-[#0B0F1A]"
                  />
                </div>

                <fieldset className="rounded-xl border border-slate-200/80 bg-gradient-to-r from-[#00A8FF]/[0.06] via-[#3D5AFE]/[0.04] to-[#7C3AED]/[0.06] px-3 py-2">
                  <legend className="px-1 font-mono text-[10.5px] font-medium uppercase tracking-wide text-slate-600">
                    Daily Gmail news updates?
                  </legend>
                  <div className="mt-1 flex items-center gap-4 text-xs text-slate-700">
                    <label className="flex cursor-pointer items-center gap-1.5">
                      <input
                        type="radio"
                        name="newsletterOptIn"
                        checked={signUpNewsletterOptIn}
                        onChange={() => setSignUpNewsletterOptIn(true)}
                        className="accent-[#3D5AFE]"
                      />
                      <span>Yes, send updates</span>
                    </label>
                    <label className="flex cursor-pointer items-center gap-1.5">
                      <input
                        type="radio"
                        name="newsletterOptIn"
                        checked={!signUpNewsletterOptIn}
                        onChange={() => setSignUpNewsletterOptIn(false)}
                        className="accent-[#3D5AFE]"
                      />
                      <span>No thanks</span>
                    </label>
                  </div>
                </fieldset>

                {signUpError && (
                  <div className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700 ring-1 ring-red-200">
                    {signUpError}
                  </div>
                )}

                <button
                  type="submit"
                  disabled={signUpLoading}
                  className="nexora-btn flex w-full cursor-pointer items-center justify-center rounded-full px-4 py-2.5 text-sm font-semibold disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {signUpLoading ? "Creating account…" : "Create account"}
                </button>
              </form>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
