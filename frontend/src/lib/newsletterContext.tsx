import { useCallback, useEffect, useState, type ReactNode } from "react";
import { useLocation } from "react-router-dom";
import { useAuthSession } from "./auth";
import { getCookieConsent } from "./cookieConsent";
import { NewsletterContext } from "./useNewsletter";

const SUBSCRIBED_KEY = "nexora_newsletter_followed_v1";
const DISMISSED_KEY = "nexora_follow_prompted_v1";

function readFlag(key: string): boolean {
  try {
    return localStorage.getItem(key) === "1";
  } catch {
    return false;
  }
}

function writeFlag(key: string, val: boolean) {
  try {
    if (val) {
      localStorage.setItem(key, "1");
    } else {
      localStorage.removeItem(key);
    }
  } catch {
    // Ignore storage restrictions
  }
}

export function NewsletterProvider({ children }: { children: ReactNode }) {
  const location = useLocation();
  const { session } = useAuthSession();

  const [isModalOpen, setIsModalOpen] = useState(false);
  const [localFollowed, setLocalFollowed] = useState<boolean>(() => readFlag(SUBSCRIBED_KEY));

  const isFollowed = Boolean(session?.newsletterSubscribed || localFollowed);

  useEffect(() => {
    if (session?.newsletterSubscribed) {
      setLocalFollowed(true);
      writeFlag(SUBSCRIBED_KEY, true);
    }
  }, [session?.newsletterSubscribed]);

  const openFollowModal = useCallback(() => {
    setIsModalOpen(true);
  }, []);

  const closeFollowModal = useCallback((dismissPrompt = true) => {
    setIsModalOpen(false);
    if (dismissPrompt) {
      writeFlag(DISMISSED_KEY, true);
    }
  }, []);

  const markFollowed = useCallback(() => {
    setLocalFollowed(true);
    writeFlag(SUBSCRIBED_KEY, true);
    writeFlag(DISMISSED_KEY, true);
  }, []);

  const markUnfollowed = useCallback(() => {
    setLocalFollowed(false);
    writeFlag(SUBSCRIBED_KEY, false);
  }, []);

  // Gentle news-site auto-prompt: waits until cookie banner has been dismissed,
  // never shows on /admin or auth routes, and triggers once per visitor on timer or 45% article scroll.
  useEffect(() => {
    const path = location.pathname;
    const isExcluded =
      path.startsWith("/admin") ||
      path === "/login" ||
      path === "/register" ||
      path === "/unsubscribe";
    if (isExcluded || isFollowed || isModalOpen || readFlag(DISMISSED_KEY)) {
      return;
    }

    let triggered = false;
    const maybeOpen = () => {
      if (triggered || readFlag(DISMISSED_KEY) || getCookieConsent() === null) {
        return;
      }
      triggered = true;
      setIsModalOpen(true);
    };

    const timer = window.setTimeout(maybeOpen, 15000);

    const onScroll = () => {
      if (!path.startsWith("/articles/")) return;
      const doc = document.documentElement;
      const scrollable = doc.scrollHeight - window.innerHeight;
      if (scrollable > 200 && window.scrollY / scrollable >= 0.45) {
        maybeOpen();
      }
    };

    window.addEventListener("scroll", onScroll, { passive: true });
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("scroll", onScroll);
    };
  }, [location.pathname, isFollowed, isModalOpen]);

  return (
    <NewsletterContext.Provider
      value={{
        isModalOpen,
        openFollowModal,
        closeFollowModal,
        isFollowed,
        markFollowed,
        markUnfollowed,
      }}
    >
      {children}
    </NewsletterContext.Provider>
  );
}
