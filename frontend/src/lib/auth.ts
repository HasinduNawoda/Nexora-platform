import { useEffect, useState } from "react";
import type { AuthSession, UserRole } from "../types";
import { api, getAuthToken, setAuthToken } from "./api";

const AUTH_CHANGE_EVENT = "nexora-auth-changed";

let cachedSession: AuthSession | null = null;
let lastCheckedToken: string | null = null;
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
    return parsed.protocol === "https:" || parsed.protocol === "http:";
  } catch {
    return false;
  }
}

export function getCachedSession(): AuthSession | null {
  if (!getAuthToken()) {
    cachedSession = null;
    lastCheckedToken = null;
  }
  return cachedSession;
}

export async function refreshAuthSession(force = false): Promise<AuthSession | null> {
  const token = getAuthToken();
  if (!token) {
    cachedSession = null;
    lastCheckedToken = null;
    notifyAuthChange();
    return null;
  }

  if (!force && lastCheckedToken === token && cachedSession) {
    return cachedSession;
  }

  if (!force && inflightCheck) {
    return inflightCheck;
  }

  inflightCheck = api
    .get<{ username: string; role?: UserRole; email?: string | null; avatarUrl?: string | null }>("/auth/me")
    .then((res) => {
      const role: UserRole = res.role === "ADMIN" ? "ADMIN" : "USER";
      cachedSession = {
        username: res.username,
        role,
        email: res.email ?? null,
        avatarUrl: res.avatarUrl ?? null,
      };
      lastCheckedToken = token;
      notifyAuthChange();
      return cachedSession;
    })
    .catch(() => {
      cachedSession = null;
      lastCheckedToken = null;
      setAuthToken(null);
      notifyAuthChange();
      return null;
    })
    .finally(() => {
      inflightCheck = null;
    });

  return inflightCheck;
}

export async function loginReader(username: string, password: string, website = ""): Promise<AuthSession | null> {
  const { token } = await api.post<{ token: string }>("/auth/user/login", {
    username: username.trim(),
    password,
    website,
  });
  setAuthToken(token);
  return refreshAuthSession(true);
}

export async function registerReader(
  username: string,
  password: string,
  website = "",
  email = ""
): Promise<AuthSession | null> {
  const trimmedEmail = email.trim();
  const { token } = await api.post<{ token: string }>("/auth/register", {
    username: username.trim(),
    password,
    website,
    ...(trimmedEmail ? { email: trimmedEmail } : {}),
  });
  setAuthToken(token);
  return refreshAuthSession(true);
}

export async function logoutSession(): Promise<void> {
  try {
    if (getAuthToken()) {
      await api.post("/auth/logout");
    }
  } catch {
    // Always clear client session state even if network call fails
  } finally {
    cachedSession = null;
    lastCheckedToken = null;
    setAuthToken(null);
    notifyAuthChange();
  }
}

export function useAuthSession() {
  const token = getAuthToken();
  const [session, setSession] = useState<AuthSession | null>(() => getCachedSession());
  const [loading, setLoading] = useState<boolean>(() => Boolean(token && lastCheckedToken !== token));

  useEffect(() => {
    const sync = () => setSession(getCachedSession());
    const unsub = subscribeAuth(sync);

    if (token && lastCheckedToken !== token) {
      setLoading(true);
      refreshAuthSession().finally(() => setLoading(false));
    } else {
      setLoading(false);
    }

    return unsub;
  }, [token]);

  return { session, loading };
}
