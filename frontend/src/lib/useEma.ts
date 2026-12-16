import { createContext, useContext } from "react";
import type { ChatMessage } from "../types";

export interface ActiveArticleContext {
  id?: number;
  slug: string;
  title: string;
}

export interface EmaContextValue {
  isOpen: boolean;
  openChat: () => void;
  closeChat: () => void;
  toggleChat: () => void;
  activeArticle: ActiveArticleContext | null;
  setActiveArticle: (article: ActiveArticleContext | null) => void;
  attachedQuote: string | null;
  setAttachedQuote: (quote: string | null) => void;
  openWithQuote: (quote: string) => void;
  messages: ChatMessage[];
  setMessages: React.Dispatch<React.SetStateAction<ChatMessage[]>>;
  resetConversation: () => void;
}

export const EmaContext = createContext<EmaContextValue | null>(null);

export function useEma() {
  const ctx = useContext(EmaContext);
  if (!ctx) {
    throw new Error("useEma must be used inside <EmaProvider>");
  }
  return ctx;
}
