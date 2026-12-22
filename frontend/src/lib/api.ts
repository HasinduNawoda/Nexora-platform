const API_URL = import.meta.env.VITE_API_URL;
const SESSION_HINT_KEY = "nexora_has_session";
const LEGACY_TOKEN_KEY = "nexora_token";

// Purge any legacy client-stored JWT left over from older versions.
try {
  localStorage.removeItem(LEGACY_TOKEN_KEY);
} catch {
  // Ignore storage restrictions
}

export function setSessionHint(active: boolean) {
  try {
    if (active) {
      localStorage.setItem(SESSION_HINT_KEY, "1");
    } else {
      localStorage.removeItem(SESSION_HINT_KEY);
    }
    localStorage.removeItem(LEGACY_TOKEN_KEY);
  } catch {
    // Ignore storage restrictions
  }
}

export function hasSessionHint(): boolean {
  try {
    return localStorage.getItem(SESSION_HINT_KEY) === "1";
  } catch {
    return false;
  }
}

export function getCsrfToken(): string {
  try {
    const match = document.cookie.match(/(?:^|;\s*)nexora_csrf=([^;]+)/);
    if (match && match[1]) {
      return decodeURIComponent(match[1]);
    }
  } catch {
    // Ignore cookie access restrictions
  }
  return "1";
}

function redirectOnExpiredSession() {
  const path = window.location.pathname;
  if (path.startsWith("/admin") && !path.startsWith("/admin/login")) {
    window.location.href = "/admin/login?expired=1";
  } else if (
    path.startsWith("/for-you") ||
    path.startsWith("/preferences") ||
    path.startsWith("/history") ||
    path.startsWith("/settings")
  ) {
    window.location.href = "/login?expired=1";
  }
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    "X-Nexora-CSRF": getCsrfToken(),
    ...(options.headers as Record<string, string> | undefined),
  };

  const res = await fetch(`${API_URL}${path}`, {
    ...options,
    credentials: "include",
    headers,
  });

  if (res.status === 401) {
    if (hasSessionHint()) {
      setSessionHint(false);
      redirectOnExpiredSession();
    }
    const text = await res.text().catch(() => "");
    throw new Error(text || "Session expired. Please log in again.");
  }

  if (!res.ok) {
    const text = await res.text().catch(() => "");
    throw new Error(text || `Request failed: ${res.status}`);
  }

  const contentType = res.headers.get("content-type") || "";
  if (contentType.includes("application/json")) {
    return res.json() as Promise<T>;
  }
  return undefined as T;
}

async function upload(path: string, file: File): Promise<{ url: string }> {
  const formData = new FormData();
  formData.append("file", file);

  // Note: no Content-Type header here — the browser sets
  // multipart/form-data with the correct boundary itself.
  const res = await fetch(`${API_URL}${path}`, {
    method: "POST",
    credentials: "include",
    headers: {
      "X-Nexora-CSRF": getCsrfToken(),
    },
    body: formData,
  });

  if (res.status === 401) {
    if (hasSessionHint()) {
      setSessionHint(false);
      redirectOnExpiredSession();
    }
    const text = await res.text().catch(() => "");
    throw new Error(text || "Session expired. Please log in again.");
  }

  if (!res.ok) {
    const text = await res.text().catch(() => "");
    throw new Error(text || `Upload failed: ${res.status}`);
  }

  return res.json();
}

export const api = {
  get: <T,>(path: string) => request<T>(path),
  post: <T,>(path: string, body?: unknown) =>
    request<T>(path, { method: "POST", body: body ? JSON.stringify(body) : undefined }),
  put: <T,>(path: string, body?: unknown) =>
    request<T>(path, { method: "PUT", body: body ? JSON.stringify(body) : undefined }),
  patch: <T,>(path: string, body?: unknown) =>
    request<T>(path, { method: "PATCH", body: body ? JSON.stringify(body) : undefined }),
  delete: <T,>(path: string) => request<T>(path, { method: "DELETE" }),
  upload,
};
