import { useCallback, useEffect, useState, type ReactNode } from "react";
import { useLocation } from "react-router-dom";
import { useAuthSession } from "./auth";
import { getCookieConsent, subscribeCookieConsentChange } from "./cookieConsent";
import { NewsletterContext } from "./useNewsletter";

const SUBSCRIBED_KEY = "nexora_newsletter_followed_v1";
const LEGACY_DISMISSED_KEY = "nexora_follow_prompted_v1";
const ENTRY_PROMPT_DELAY_MS = 1500;
const POST_COOKIE_DELAY_MS = 350;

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
  const { session, loading: authLoading } = useAuthSession();

  const [isModalOpen, setIsModalOpen] = useState(false);
  const [dismissedThisVisit, setDismissedThisVisit] = useState(false);
  const [localFollowed, setLocalFollowed] = useState<boolean>(() => readFlag(SUBSCRIBED_KEY));

  const isFollowed = Boolean(session?.newsletterSubscribed || localFollowed);

  useEffect(() => {
    // Clear legacy permanent-dismiss flag so non-followers see the prompt on entry.
    writeFlag(LEGACY_DISMISSED_KEY, false);
  }, []);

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
      setDismissedThisVisit(true);
    }
  }, []);

  const markFollowed = useCallback(() => {
    setLocalFollowed(true);
    setDismissedThisVisit(true);
    writeFlag(SUBSCRIBED_KEY, true);
  }, []);

  const markUnfollowed = useCallback(() => {
    setLocalFollowed(false);
    writeFlag(SUBSCRIBED_KEY, false);
  }, []);

  // Show the Follow prompt on each site entry until the visitor follows.
  // Waits for auth session resolution and any open CookieBanner choice so popups don't collide.
  useEffect(() => {
    const path = location.pathname;
    const isExcluded =
      path.startsWith("/admin") ||
      path === "/login" ||
      path === "/register" ||
      path === "/unsubscribe";
    if (isExcluded || authLoading || isFollowed || isModalOpen || dismissedThisVisit) {
      return;
    }

    let opened = false;
    let timerId: number | undefined;

    const scheduleOpen = (delayMs: number) => {
      if (opened || getCookieConsent() === null) {
        return;
      }
      if (timerId !== undefined) {
        window.clearTimeout(timerId);
      }
      timerId = window.setTimeout(() => {
        if (opened || getCookieConsent() === null) {
          return;
        }
        opened = true;
        setIsModalOpen(true);
      }, delayMs);
    };

    if (getCookieConsent() !== null) {
      scheduleOpen(ENTRY_PROMPT_DELAY_MS);
    }

    const unsubscribeConsent = subscribeCookieConsentChange(() => {
      scheduleOpen(POST_COOKIE_DELAY_MS);
    });

    return () => {
      unsubscribeConsent();
      if (timerId !== undefined) {
        window.clearTimeout(timerId);
      }
    };
  }, [location.pathname, authLoading, isFollowed, isModalOpen, dismissedThisVisit]);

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
