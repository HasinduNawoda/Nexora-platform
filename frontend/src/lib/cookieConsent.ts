export interface CookieConsentState {
  essential: true;
  preferences: boolean;
  updatedAt: string;
}

const STORAGE_KEY = "nexora_cookie_consent_v1";
const CONSENT_COOKIE_NAME = "nexora_consent";
const CHANGE_EVENT = "nexora-cookie-consent-changed";
const OPEN_EVENT = "nexora-cookie-banner-open";
const SIX_MONTHS_SECONDS = 60 * 60 * 24 * 180;

export function getCookieConsent(): CookieConsentState | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<CookieConsentState>;
    if (typeof parsed.preferences !== "boolean") return null;
    return {
      essential: true,
      preferences: parsed.preferences,
      updatedAt: typeof parsed.updatedAt === "string" ? parsed.updatedAt : new Date().toISOString(),
    };
  } catch {
    return null;
  }
}

export function saveCookieConsent(preferences: boolean): CookieConsentState {
  const next: CookieConsentState = {
    essential: true,
    preferences,
    updatedAt: new Date().toISOString(),
  };

  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // Ignore storage quota / privacy mode restrictions
  }

  try {
    const value = preferences ? "all" : "essential";
    const secureAttr = window.location.protocol === "https:" ? "; Secure" : "";
    document.cookie = `${CONSENT_COOKIE_NAME}=${value}; Path=/; Max-Age=${SIX_MONTHS_SECONDS}; SameSite=Lax${secureAttr}`;
  } catch {
    // Ignore cookie write restrictions
  }

  window.dispatchEvent(new Event(CHANGE_EVENT));
  return next;
}

export function openCookieSettings(): void {
  window.dispatchEvent(new Event(OPEN_EVENT));
}

export function subscribeCookieBannerOpen(callback: () => void): () => void {
  window.addEventListener(OPEN_EVENT, callback);
  return () => window.removeEventListener(OPEN_EVENT, callback);
}

export function subscribeCookieConsentChange(callback: () => void): () => void {
  window.addEventListener(CHANGE_EVENT, callback);
  return () => window.removeEventListener(CHANGE_EVENT, callback);
}
