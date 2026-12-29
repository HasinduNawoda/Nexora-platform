import { useEffect, useState } from "react";
import type { AuthSession, UserRole } from "../types";
import { api, hasSessionHint, setSessionHint } from "./api";

const AUTH_CHANGE_EVENT = "nexora-auth-changed";

let cachedSession: AuthSession | null = null;
let sessionChecked = false;
let inflightCheck: Promise<AuthSession | null> | null = null;

function notifyAuthChange() {
  window.dispatchEvent(new Event(AUTH_CHANGE_EVENT));
}

export function subscribeAuth(callback: () => void): () => void {
  window.addEventListener(AUTH_CHANGE_EVENT, callback);
  return () => window.removeEventListener(AUTH_CHANGE_EVENT, callback);
}

export function isSafeAvatarUrl(raw?: string | null): boolean {
  if (!raw) return false;
  const trimmed = raw.trim();
  if (/^data:image\/(png|jpeg|jpg|webp|gif);base64,[A-Za-z0-9+/=]+$/i.test(trimmed)) {
    return true;
  }
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === "https:";
  } catch {
    return false;
  }
}

export function getCachedSession(): AuthSession | null {
  if (!hasSessionHint() && !cachedSession) {
    return null;
  }
  return cachedSession;
}

export async function refreshAuthSession(force = false): Promise<AuthSession | null> {
  if (!force && !hasSessionHint()) {
    cachedSession = null;
    sessionChecked = true;
    notifyAuthChange();
    return null;
  }

  if (!force && sessionChecked && cachedSession) {
    return cachedSession;
  }

  if (!force && inflightCheck) {
    return inflightCheck;
  }

  inflightCheck = api
    .get<{
      username: string;
      role?: UserRole;
      email?: string | null;
      avatarUrl?: string | null;
      newsletterSubscribed?: boolean;
    }>("/auth/me")
    .then((res) => {
      const role: UserRole = res.role === "ADMIN" ? "ADMIN" : "USER";
      cachedSession = {
        username: res.username,
        role,
        email: res.email ?? null,
        avatarUrl: res.avatarUrl ?? null,
        newsletterSubscribed: Boolean(res.newsletterSubscribed),
      };
      sessionChecked = true;
      setSessionHint(true);
      notifyAuthChange();
      return cachedSession;
    })
    .catch(() => {
      cachedSession = null;
      sessionChecked = true;
      setSessionHint(false);
      notifyAuthChange();
      return null;
    })
    .finally(() => {
      inflightCheck = null;
    });

  return inflightCheck;
}

export async function loginAdmin(username: string, password: string, website = ""): Promise<AuthSession | null> {
  await api.post("/auth/login", {
    username: username.trim(),
    password,
    website,
  });
  setSessionHint(true);
  return refreshAuthSession(true);
}

export async function loginReader(username: string, password: string, website = ""): Promise<AuthSession | null> {
  await api.post("/auth/user/login", {
    username: username.trim(),
    password,
    website,
  });
  setSessionHint(true);
  return refreshAuthSession(true);
}

export async function registerReader(
  username: string,
  password: string,
  website = "",
  email = "",
  newsletterOptIn = false
): Promise<AuthSession | null> {
  const trimmedEmail = email.trim();
  await api.post("/auth/register", {
    username: username.trim(),
    password,
    website,
    newsletterOptIn,
    ...(trimmedEmail ? { email: trimmedEmail } : {}),
  });
  setSessionHint(true);
  return refreshAuthSession(true);
}

export async function logoutSession(): Promise<void> {
  try {
    if (hasSessionHint() || cachedSession) {
      await api.post("/auth/logout");
    }
  } catch {
    // Always clear client session state even if network call fails
  } finally {
    cachedSession = null;
    sessionChecked = true;
    setSessionHint(false);
    notifyAuthChange();
  }
}

export function useAuthSession() {
  const hinted = hasSessionHint();
  const [session, setSession] = useState<AuthSession | null>(() => getCachedSession());
  const [loading, setLoading] = useState<boolean>(() => Boolean(hinted && !sessionChecked));

  useEffect(() => {
    const sync = () => setSession(getCachedSession());
    const unsub = subscribeAuth(sync);

    if (hinted && !sessionChecked) {
      setLoading(true);
      refreshAuthSession().finally(() => setLoading(false));
    } else {
      setLoading(false);
    }

    return unsub;
  }, [hinted]);

  return { session, loading };
}
