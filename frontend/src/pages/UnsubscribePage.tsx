import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import Logo from "../components/Logo";
import { unsubscribeFromNewsletter } from "../lib/newsletterApi";

export default function UnsubscribePage() {
  const [searchParams] = useSearchParams();
  const token = searchParams.get("token") ?? "";

  const [status, setStatus] = useState<"loading" | "success" | "error">(() =>
    token ? "loading" : "error"
  );
  const [message, setMessage] = useState<string>(() =>
    token ? "Updating your subscription preference…" : "Missing or invalid unsubscribe token."
  );

  useEffect(() => {
    if (!token) return;
    let cancelled = false;

    unsubscribeFromNewsletter(token)
      .then((res) => {
        if (!cancelled) {
          setStatus("success");
          setMessage(res.message || "You have been unsubscribed from Nexora daily email updates.");
          try {
            localStorage.removeItem("nexora_newsletter_followed_v1");
          } catch {
            // Ignore storage issues
          }
        }
      })
      .catch((err) => {
        if (!cancelled) {
          setStatus("error");
          let msg = "This unsubscribe link is invalid or has expired.";
          if (err instanceof Error && err.message) {
            try {
              const parsed = JSON.parse(err.message) as Record<string, string>;
              if (parsed.error) msg = parsed.error;
            } catch {
              msg = err.message;
            }
          }
          setMessage(msg);
        }
      });

    return () => {
      cancelled = true;
    };
  }, [token]);

  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-[#F7F8FA] px-4 py-12">
      <div className="mb-6">
        <Logo size="lg" />
      </div>

      <div className="relative w-full max-w-md overflow-hidden rounded-2xl border border-white/60 bg-gradient-to-br from-white/70 via-white/45 to-white/55 p-7 text-center text-[#0B0F1A] shadow-[0_24px_60px_-14px_rgba(61,90,254,0.22)] ring-1 ring-[#3D5AFE]/20 backdrop-blur-md">
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 bg-gradient-to-br from-[#00A8FF]/[0.12] via-[#3D5AFE]/[0.08] to-[#7C3AED]/[0.14]"
        />
        <div className="relative z-10">
          <p className="font-mono text-[11px] font-semibold uppercase tracking-widest text-[#3D5AFE]">
            Email Preferences
          </p>
          <h1 className="mt-2 font-display text-2xl font-bold text-[#0B0F1A]">
            {status === "loading"
              ? "One moment…"
              : status === "success"
                ? "Unsubscribed"
                : "Could not unsubscribe"}
          </h1>
          <p className="mt-3 text-sm leading-relaxed text-slate-700">{message}</p>

          <div className="mt-6 flex justify-center gap-3">
            <Link
              to="/"
              className="rounded-xl bg-[#0B0F1A] px-5 py-2.5 text-xs font-semibold text-white transition hover:bg-slate-800"
            >
              Back to Nexora
            </Link>
          </div>
        </div>
      </div>
    </div>
  );
}
