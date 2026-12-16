import { useCallback, useEffect, useState } from "react";
import type { ChatMessage } from "../types";
import { EmaContext, type ActiveArticleContext } from "./useEma";

const SESSION_STORAGE_KEY = "nexora_ema_messages_v1";
const MAX_PERSISTED_MESSAGES = 50;

function loadSessionMessages(): ChatMessage[] {
  try {
    const raw = sessionStorage.getItem(SESSION_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function EmaProvider({ children }: { children: React.ReactNode }) {
  const [isOpen, setIsOpen] = useState(false);
  const [activeArticle, setActiveArticle] = useState<ActiveArticleContext | null>(null);
  const [attachedQuote, setAttachedQuote] = useState<string | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>(() => loadSessionMessages());

  useEffect(() => {
    try {
      sessionStorage.setItem(
        SESSION_STORAGE_KEY,
        JSON.stringify(messages.slice(-MAX_PERSISTED_MESSAGES))
      );
    } catch {
      // Ignore storage quota issues; in-memory state still works for the session.
    }
  }, [messages]);

  const openChat = useCallback(() => setIsOpen(true), []);
  const closeChat = useCallback(() => setIsOpen(false), []);
  const toggleChat = useCallback(() => setIsOpen((prev) => !prev), []);

  const openWithQuote = useCallback((quote: string) => {
    const trimmed = quote.trim().slice(0, 2000);
    if (!trimmed) return;
    setAttachedQuote(trimmed);
    setIsOpen(true);
  }, []);

  const resetConversation = useCallback(() => {
    setMessages([]);
    setAttachedQuote(null);
    try {
      sessionStorage.removeItem(SESSION_STORAGE_KEY);
    } catch {
      // Ignore storage errors.
    }
  }, []);

  return (
    <EmaContext.Provider
      value={{
        isOpen,
        openChat,
        closeChat,
        toggleChat,
        activeArticle,
        setActiveArticle,
        attachedQuote,
        setAttachedQuote,
        openWithQuote,
        messages,
        setMessages,
        resetConversation,
      }}
    >
      {children}
    </EmaContext.Provider>
  );
}
