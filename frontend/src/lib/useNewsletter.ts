import { createContext, useContext } from "react";

export interface NewsletterContextValue {
  isModalOpen: boolean;
  openFollowModal: () => void;
  closeFollowModal: (dismissPrompt?: boolean) => void;
  isFollowed: boolean;
  markFollowed: () => void;
  markUnfollowed: () => void;
}

export const NewsletterContext = createContext<NewsletterContextValue | null>(null);

export function useNewsletter() {
  const ctx = useContext(NewsletterContext);
  if (!ctx) {
    throw new Error("useNewsletter must be used within NewsletterProvider");
  }
  return ctx;
}
