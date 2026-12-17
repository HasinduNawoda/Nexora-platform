import { useEffect, useState } from "react";
import type { ReadingFontSize } from "../types";
import { useAuthSession } from "./auth";
import { fetchFeedSettings } from "./userApi";

export interface LocalReaderSettings {
  emaWidgetEnabled: boolean;
  highlightAskEnabled: boolean;
  readingFontSize: ReadingFontSize;
}

const STORAGE_KEY = "nexora_reader_settings";
const CHANGE_EVENT = "nexora-reader-settings-changed";

const DEFAULT_SETTINGS: LocalReaderSettings = {
  emaWidgetEnabled: true,
  highlightAskEnabled: true,
  readingFontSize: "STANDARD",
};

let syncedUsername: string | null = null;

function readStoredSettings(): LocalReaderSettings {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return DEFAULT_SETTINGS;
    const parsed = JSON.parse(raw) as Partial<LocalReaderSettings>;
    const font: ReadingFontSize =
      parsed.readingFontSize === "COMPACT" ||
      parsed.readingFontSize === "STANDARD" ||
      parsed.readingFontSize === "LARGE"
        ? parsed.readingFontSize
        : "STANDARD";
    return {
      emaWidgetEnabled: typeof parsed.emaWidgetEnabled === "boolean" ? parsed.emaWidgetEnabled : true,
      highlightAskEnabled:
        typeof parsed.highlightAskEnabled === "boolean" ? parsed.highlightAskEnabled : true,
      readingFontSize: font,
    };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

export function setLocalReaderSettings(next: LocalReaderSettings): void {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  } catch {
    // Ignore storage quota issues
  }
  window.dispatchEvent(new Event(CHANGE_EVENT));
}

export function useReaderSettings() {
  const { session } = useAuthSession();
  const [settings, setSettings] = useState<LocalReaderSettings>(() => readStoredSettings());

  useEffect(() => {
    const sync = () => setSettings(readStoredSettings());
    window.addEventListener(CHANGE_EVENT, sync);
    return () => window.removeEventListener(CHANGE_EVENT, sync);
  }, []);

  useEffect(() => {
    if (session?.role !== "USER") {
      syncedUsername = null;
      return;
    }
    if (syncedUsername === session.username) return;
    syncedUsername = session.username;

    let cancelled = false;
    fetchFeedSettings()
      .then((res) => {
        if (cancelled) return;
        const next: LocalReaderSettings = {
          emaWidgetEnabled: res.emaWidgetEnabled,
          highlightAskEnabled: res.highlightAskEnabled,
          readingFontSize: res.readingFontSize,
        };
        setLocalReaderSettings(next);
      })
      .catch(() => {
        // Keep cached defaults if offline/unauthenticated
      });

    return () => {
      cancelled = true;
    };
  }, [session?.role, session?.username]);

  return settings;
}
