import { useEffect, useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { AnimatePresence, motion } from "framer-motion";
import {
  getCookieConsent,
  saveCookieConsent,
  subscribeCookieBannerOpen,
} from "../lib/cookieConsent";

/**
 * Subtle bitten-cookie line watermark positioned in the top-right corner
 * inside the frosted-glass consent card.
 */
function CookieWatermark() {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 120 120"
      fill="none"
      className="pointer-events-none absolute -top-5 -right-5 h-32 w-32 select-none text-[#3D5AFE]/[0.15]"
    >
      {/* Outer bitten cookie silhouette */}
      <path
        d="M66 12C64.2 19.8 68.5 28.2 76.2 31.2C83.8 34.2 92.2 30.8 95.8 23.6C103.5 32.8 108 44.6 108 57.5C108 86.5 84.5 110 55.5 110C26.5 110 3 86.5 3 57.5C3 28.5 26.5 5 55.5 5C59.2 5 62.7 5.4 66 6.1V12Z"
        stroke="currentColor"
        strokeWidth="6.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      {/* Bite indentation contour */}
      <path
        d="M72 6.8C70.4 14.5 74.8 22.4 82.4 25.1C89.4 27.6 97.1 24.4 100.3 17.7"
        stroke="currentColor"
        strokeWidth="5"
        strokeLinecap="round"
        opacity="0.6"
      />
      {/* Chocolate chips / dots */}
      <circle cx="38" cy="40" r="5" fill="currentColor" />
      <circle cx="62" cy="54" r="4.5" fill="currentColor" />
      <circle cx="34" cy="70" r="4.5" fill="currentColor" />
      <circle cx="58" cy="84" r="5.5" fill="currentColor" />
      <circle cx="80" cy="69" r="4" fill="currentColor" />
    </svg>
  );
}

export default function CookieBanner() {
  const location = useLocation();
  const isAdminRoute = location.pathname.startsWith("/admin");

  const [visible, setVisible] = useState<boolean>(() => getCookieConsent() === null);
  const [customizing, setCustomizing] = useState(false);
  const [preferencesEnabled, setPreferencesEnabled] = useState<boolean>(
    () => getCookieConsent()?.preferences ?? true
  );

  useEffect(() => {
    return subscribeCookieBannerOpen(() => {
      const current = getCookieConsent();
      setPreferencesEnabled(current?.preferences ?? true);
      setCustomizing(true);
      setVisible(true);
    });
  }, []);

  if (isAdminRoute) {
    return null;
  }

  const handleAcceptAll = () => {
    saveCookieConsent(true);
    setPreferencesEnabled(true);
    setCustomizing(false);
    setVisible(false);
  };

  const handleRejectAll = () => {
    saveCookieConsent(false);
    setPreferencesEnabled(false);
    setCustomizing(false);
    setVisible(false);
  };

  const handleSaveCustom = () => {
    saveCookieConsent(preferencesEnabled);
    setCustomizing(false);
    setVisible(false);
  };

  return (
    <AnimatePresence>
      {visible && (
        <motion.aside
          key="nexora-cookie-banner"
          role="dialog"
          aria-modal="false"
          aria-labelledby="nexora-cookie-title"
          initial={{ opacity: 0, y: 18, scale: 0.97 }}
          animate={{ opacity: 1, y: 0, scale: 1 }}
          exit={{ opacity: 0, y: 14, scale: 0.97 }}
          transition={{ duration: 0.22, ease: "easeOut" }}
          className="fixed right-4 bottom-24 left-4 z-40 sm:right-5 sm:bottom-5 sm:left-auto sm:w-[min(660px,calc(100vw-112px))]"
        >
          <div className="relative overflow-hidden rounded-2xl border border-white/50 bg-gradient-to-br from-white/10 via-white/[0.03] to-white/[0.07] p-6 text-[#0B0F1A] shadow-[0_24px_60px_-14px_rgba(61,90,254,0.28),0_10px_28px_-10px_rgba(124,58,237,0.18),inset_0_1.5px_0_rgba(255,255,255,0.75),inset_1px_0_0_rgba(255,255,255,0.4),inset_0_-1px_0_rgba(124,58,237,0.14)] ring-1 ring-[#3D5AFE]/25 backdrop-blur-md backdrop-saturate-[180%]">
            {/* Translucent Nexora cyan -> indigo -> violet glass gradient */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 bg-gradient-to-br from-[#00A8FF]/[0.16] via-[#3D5AFE]/[0.11] to-[#7C3AED]/[0.18]"
            />
            {/* Subtle diagonal glass light reflection */}
            <div
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 bg-gradient-to-tr from-transparent via-white/[0.02] to-white/10"
            />
            <CookieWatermark />

            <div className="relative z-10">
              <h2
                id="nexora-cookie-title"
                className="font-display text-[17px] font-bold tracking-tight text-[#0B0F1A]"
              >
                We value your privacy
              </h2>

              <p className="mt-2 text-[13.5px] leading-relaxed text-slate-900/85">
                We use essential cookies to keep your sign-in and security active, and optional
                preference cookies to enhance your reading experience. By clicking &quot;Accept
                All&quot;, you agree to our cookie use.{" "}
                <Link
                  to="/privacy"
                  className="font-medium text-[#0B0F1A] underline decoration-slate-900/45 underline-offset-2 transition-colors hover:text-[#3D5AFE] hover:decoration-[#3D5AFE]"
                >
                  Privacy Policy
                </Link>
              </p>

              <AnimatePresence initial={false}>
                {customizing && (
                  <motion.div
                    initial={{ opacity: 0, height: 0 }}
                    animate={{ opacity: 1, height: "auto" }}
                    exit={{ opacity: 0, height: 0 }}
                    transition={{ duration: 0.18, ease: "easeOut" }}
                    className="overflow-hidden"
                  >
                    <div className="mt-4 space-y-2.5 rounded-xl border border-white/35 bg-white/10 p-3.5 text-xs shadow-[inset_0_1px_0_rgba(255,255,255,0.5)] ring-1 ring-[#3D5AFE]/10 backdrop-blur-sm">
                      <div className="flex items-start justify-between gap-3">
                        <div>
                          <p className="font-semibold text-[#0B0F1A]">Strictly Necessary</p>
                          <p className="mt-0.5 text-slate-800/85">
                            Required for sign-in sessions, CSRF protection, and security checks.
                          </p>
                        </div>
                        <span className="shrink-0 rounded-full bg-slate-900/12 px-2 py-0.5 font-mono text-[10px] font-medium text-[#0B0F1A]">
                          Always on
                        </span>
                      </div>

                      <div className="border-t border-slate-900/12 pt-2.5">
                        <label className="flex cursor-pointer items-start justify-between gap-3">
                          <div>
                            <span className="font-semibold text-[#0B0F1A]">
                              Preferences &amp; Experience
                            </span>
                            <p className="mt-0.5 text-slate-800/85">
                              Remembers your reading font size, assistant state, and UI settings.
                            </p>
                          </div>
                          <input
                            type="checkbox"
                            checked={preferencesEnabled}
                            onChange={(e) => setPreferencesEnabled(e.target.checked)}
                            className="mt-0.5 h-4 w-4 shrink-0 cursor-pointer accent-[#0B0F1A]"
                          />
                        </label>
                      </div>
                    </div>
                  </motion.div>
                )}
              </AnimatePresence>

              <div className="mt-5 flex items-center justify-between gap-2">
                {customizing ? (
                  <>
                    <button
                      type="button"
                      onClick={() => setCustomizing(false)}
                      className="cursor-pointer rounded-xl px-3 py-2 text-[13px] font-medium text-[#0B0F1A]/80 transition-colors hover:bg-white/45 hover:text-[#0B0F1A]"
                    >
                      Back
                    </button>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={handleRejectAll}
                        className="cursor-pointer rounded-xl px-3.5 py-2 text-[13px] font-medium text-[#0B0F1A]/80 transition-colors hover:bg-white/45 hover:text-[#0B0F1A]"
                      >
                        Reject All
                      </button>
                      <button
                        type="button"
                        onClick={handleSaveCustom}
                        className="cursor-pointer rounded-xl bg-[#0B0F1A]/90 px-4 py-2 text-[13px] font-semibold text-white shadow-sm backdrop-blur-md transition-all hover:bg-[#0B0F1A] active:scale-[0.98]"
                      >
                        Save Preferences
                      </button>
                    </div>
                  </>
                ) : (
                  <>
                    <button
                      type="button"
                      onClick={() => setCustomizing(true)}
                      className="cursor-pointer rounded-xl px-3 py-2 text-[13px] font-medium text-[#0B0F1A]/85 transition-colors hover:bg-white/45 hover:text-[#0B0F1A]"
                    >
                      Customize
                    </button>
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={handleRejectAll}
                        className="cursor-pointer rounded-xl px-3.5 py-2 text-[13px] font-medium text-[#0B0F1A]/85 transition-colors hover:bg-white/45 hover:text-[#0B0F1A]"
                      >
                        Reject All
                      </button>
                      <button
                        type="button"
                        onClick={handleAcceptAll}
                        className="cursor-pointer rounded-xl bg-[#0B0F1A]/90 px-4.5 py-2 text-[13px] font-semibold text-white shadow-sm backdrop-blur-md transition-all hover:bg-[#0B0F1A] active:scale-[0.98]"
                      >
                        Accept All
                      </button>
                    </div>
                  </>
                )}
              </div>
            </div>
          </div>
        </motion.aside>
      )}
    </AnimatePresence>
  );
}
