import type { ChatRequest, ChatResponse } from "../types";
import { getCsrfToken, hasSessionHint, setSessionHint } from "./api";

const API_URL = (import.meta.env.VITE_API_URL || "/api").replace(/\/+$/, "");

function extractErrorMessage(rawText: string, status: number): string {
  if (rawText) {
    try {
      const parsed = JSON.parse(rawText) as Record<string, string>;
      if (parsed.error) return parsed.error;
      const firstFieldMsg = Object.values(parsed)[0];
      if (typeof firstFieldMsg === "string" && firstFieldMsg) return firstFieldMsg;
    } catch {
      return rawText;
    }
  }
  return `Ema couldn't respond right now (HTTP ${status}). Please try again.`;
}

export async function sendChatMessage(
  payload: ChatRequest,
  signal?: AbortSignal
): Promise<ChatResponse> {
  const res = await fetch(`${API_URL}/chat`, {
    method: "POST",
    credentials: "include",
    headers: {
      "Content-Type": "application/json",
      "X-Nexora-CSRF": getCsrfToken(),
    },
    body: JSON.stringify(payload),
    signal,
  });

  if (res.status === 401 && hasSessionHint()) {
    setSessionHint(false);
  }

  if (!res.ok) {
    const rawText = await res.text().catch(() => "");
    throw new Error(extractErrorMessage(rawText, res.status));
  }

  return res.json() as Promise<ChatResponse>;
}
