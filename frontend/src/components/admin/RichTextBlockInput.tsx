import { useCallback, useEffect, useRef, useState } from "react";
import { isSafeLinkUrl } from "../../lib/richText";

interface SelectionState {
  start: number;
  end: number;
  top: number;
  left: number;
  placeBelow: boolean;
}

const MIRROR_STYLE_PROPS = [
  "boxSizing",
  "width",
  "fontFamily",
  "fontSize",
  "fontWeight",
  "fontStyle",
  "letterSpacing",
  "lineHeight",
  "textTransform",
  "wordSpacing",
  "textIndent",
  "paddingTop",
  "paddingRight",
  "paddingBottom",
  "paddingLeft",
  "borderTopWidth",
  "borderRightWidth",
  "borderBottomWidth",
  "borderLeftWidth",
] as const;

/** Computes viewport coordinates for the center of a textarea selection range. */
function getSelectionViewportPosition(textarea: HTMLTextAreaElement, start: number, end: number) {
  const rect = textarea.getBoundingClientRect();
  const computed = window.getComputedStyle(textarea);

  const mirror = document.createElement("div");
  mirror.style.position = "fixed";
  mirror.style.visibility = "hidden";
  mirror.style.pointerEvents = "none";
  mirror.style.whiteSpace = "pre-wrap";
  mirror.style.wordWrap = "break-word";
  mirror.style.overflowWrap = "break-word";
  mirror.style.top = "0px";
  mirror.style.left = "-9999px";

  for (const prop of MIRROR_STYLE_PROPS) {
    mirror.style[prop] = computed[prop];
  }

  const mid = Math.floor((start + end) / 2);
  mirror.textContent = textarea.value.slice(0, mid);
  const marker = document.createElement("span");
  marker.textContent = textarea.value.slice(mid, end) || "\u200b";
  mirror.appendChild(marker);

  document.body.appendChild(mirror);
  const markerLeft = marker.offsetLeft;
  const markerTop = marker.offsetTop;
  const lineHeight = parseFloat(computed.lineHeight) || 20;
  document.body.removeChild(mirror);

  const rawTop = rect.top + (markerTop - textarea.scrollTop);
  const rawLeft = rect.left + (markerLeft - textarea.scrollLeft);

  const placeBelow = rawTop < 64;
  const top = placeBelow ? rawTop + lineHeight + 8 : rawTop - 8;
  const left = Math.max(120, Math.min(window.innerWidth - 120, rawLeft));

  return { top, left, placeBelow };
}

function toggleWrap(
  value: string,
  start: number,
  end: number,
  prefix: string,
  suffix: string
): { nextValue: string; nextStart: number; nextEnd: number } {
  const selected = value.slice(start, end);
  const before = value.slice(0, start);
  const after = value.slice(end);

  // Case 1: prefix/suffix are right outside the current selection
  if (before.endsWith(prefix) && after.startsWith(suffix)) {
    return {
      nextValue: before.slice(0, before.length - prefix.length) + selected + after.slice(suffix.length),
      nextStart: start - prefix.length,
      nextEnd: end - prefix.length,
    };
  }

  // Case 2: selection itself starts with prefix and ends with suffix
  if (selected.startsWith(prefix) && selected.endsWith(suffix) && selected.length >= prefix.length + suffix.length) {
    const inner = selected.slice(prefix.length, selected.length - suffix.length);
    return {
      nextValue: before + inner + after,
      nextStart: start,
      nextEnd: start + inner.length,
    };
  }

  // Case 3: wrap selection
  return {
    nextValue: before + prefix + selected + suffix + after,
    nextStart: start + prefix.length,
    nextEnd: end + prefix.length,
  };
}

function normalizeLinkInput(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return "";
  if (/^(https?:\/\/|mailto:|\/)/i.test(trimmed)) return trimmed;
  return `https://${trimmed}`;
}

export default function RichTextBlockInput({
  value,
  onChange,
  placeholder = "Write a paragraph…",
}: {
  value: string;
  onChange: (next: string) => void;
  placeholder?: string;
}) {
  const textareaRef = useRef<HTMLTextAreaElement>(null);
  const popoverRef = useRef<HTMLDivElement>(null);
  const linkInputRef = useRef<HTMLInputElement>(null);

  const [selection, setSelection] = useState<SelectionState | null>(null);
  const [linkMode, setLinkMode] = useState(false);
  const [linkUrl, setLinkUrl] = useState("");
  const [linkError, setLinkError] = useState<string | null>(null);

  const syncSelection = useCallback(() => {
    const ta = textareaRef.current;
    if (!ta) return;
    const { selectionStart, selectionEnd } = ta;
    if (selectionStart === selectionEnd) {
      if (!linkMode) setSelection(null);
      return;
    }
    const pos = getSelectionViewportPosition(ta, selectionStart, selectionEnd);
    setSelection({ start: selectionStart, end: selectionEnd, ...pos });
  }, [linkMode]);

  useEffect(() => {
    if (!selection) return;
    const handleOutside = (e: MouseEvent) => {
      const target = e.target as Node;
      if (textareaRef.current?.contains(target) || popoverRef.current?.contains(target)) return;
      setSelection(null);
      setLinkMode(false);
      setLinkError(null);
    };
    const handleScroll = () => {
      if (!linkMode) setSelection(null);
    };
    document.addEventListener("mousedown", handleOutside);
    window.addEventListener("scroll", handleScroll, true);
    return () => {
      document.removeEventListener("mousedown", handleOutside);
      window.removeEventListener("scroll", handleScroll, true);
    };
  }, [selection, linkMode]);

  useEffect(() => {
    if (linkMode) {
      requestAnimationFrame(() => linkInputRef.current?.focus());
    }
  }, [linkMode]);

  const applyWrap = (prefix: string, suffix: string) => {
    const ta = textareaRef.current;
    const start = selection?.start ?? ta?.selectionStart ?? 0;
    const end = selection?.end ?? ta?.selectionEnd ?? 0;
    if (start === end) return;

    const { nextValue, nextStart, nextEnd } = toggleWrap(value, start, end, prefix, suffix);
    onChange(nextValue);

    requestAnimationFrame(() => {
      const el = textareaRef.current;
      if (!el) return;
      el.focus();
      el.setSelectionRange(nextStart, nextEnd);
      const pos = getSelectionViewportPosition(el, nextStart, nextEnd);
      setSelection({ start: nextStart, end: nextEnd, ...pos });
    });
  };

  const openLinkEditor = () => {
    if (!selection) return;
    const selected = value.slice(selection.start, selection.end).trim();
    const existingMd = selected.match(/^\[([^\]]+)\]\(([^)]+)\)$/);
    if (existingMd) {
      setLinkUrl(existingMd[2]);
    } else if (isSafeLinkUrl(selected)) {
      setLinkUrl(selected);
    } else {
      setLinkUrl("");
    }
    setLinkError(null);
    setLinkMode(true);
  };

  const applyLink = () => {
    if (!selection) return;
    const normalized = normalizeLinkInput(linkUrl);
    if (!isSafeLinkUrl(normalized)) {
      setLinkError("Enter a valid http(s)://, mailto:, or /path URL");
      return;
    }

    const selected = value.slice(selection.start, selection.end);
    const existingMd = selected.match(/^\[([^\]]+)\]\(([^)]+)\)$/);
    const label = existingMd ? existingMd[1] : selected || normalized;
    const replacement = `[${label}](${normalized})`;

    const nextValue = value.slice(0, selection.start) + replacement + value.slice(selection.end);
    const nextStart = selection.start;
    const nextEnd = selection.start + replacement.length;

    onChange(nextValue);
    setLinkMode(false);
    setLinkUrl("");
    setLinkError(null);
    setSelection(null);

    requestAnimationFrame(() => {
      const el = textareaRef.current;
      if (!el) return;
      el.focus();
      el.setSelectionRange(nextStart, nextEnd);
    });
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if (!(e.ctrlKey || e.metaKey) || e.altKey) return;
    const key = e.key.toLowerCase();
    if (!["b", "i", "u", "k"].includes(key)) return;

    const ta = textareaRef.current;
    if (!ta || ta.selectionStart === ta.selectionEnd) return;

    e.preventDefault();
    if (key === "b") applyWrap("**", "**");
    else if (key === "i") applyWrap("*", "*");
    else if (key === "u") applyWrap("<u>", "</u>");
    else if (key === "k") {
      const pos = getSelectionViewportPosition(ta, ta.selectionStart, ta.selectionEnd);
      setSelection({ start: ta.selectionStart, end: ta.selectionEnd, ...pos });
      const selected = value.slice(ta.selectionStart, ta.selectionEnd).trim();
      setLinkUrl(isSafeLinkUrl(selected) ? selected : "");
      setLinkError(null);
      setLinkMode(true);
    }
  };

  return (
    <div className="relative">
      <textarea
        ref={textareaRef}
        rows={4}
        value={value}
        onChange={(e) => {
          onChange(e.target.value);
          if (!linkMode) setSelection(null);
        }}
        onMouseUp={syncSelection}
        onKeyUp={(e) => {
          if (e.shiftKey || e.key === "ArrowLeft" || e.key === "ArrowRight" || e.key === "ArrowUp" || e.key === "ArrowDown") {
            syncSelection();
          }
        }}
        onSelect={syncSelection}
        onKeyDown={handleKeyDown}
        placeholder={placeholder}
        className="w-full resize-y rounded-md border border-zinc-200 px-3 py-2 text-sm leading-relaxed text-zinc-700 outline-none focus:border-indigo-500 focus:ring-2 focus:ring-indigo-500/20"
      />

      {selection && (
        <div
          ref={popoverRef}
          style={{
            top: selection.top,
            left: selection.left,
            transform: selection.placeBelow ? "translate(-50%, 0)" : "translate(-50%, -100%)",
          }}
          className="fixed z-50 rounded-lg border border-zinc-700 bg-zinc-900 px-1.5 py-1 text-white shadow-xl"
        >
          {linkMode ? (
            <div className="flex flex-col gap-1 p-1">
              <div className="flex items-center gap-1.5">
                <input
                  ref={linkInputRef}
                  type="url"
                  value={linkUrl}
                  onChange={(e) => {
                    setLinkUrl(e.target.value);
                    setLinkError(null);
                  }}
                  onKeyDown={(e) => {
                    if (e.key === "Enter") {
                      e.preventDefault();
                      applyLink();
                    } else if (e.key === "Escape") {
                      e.preventDefault();
                      setLinkMode(false);
                      setLinkError(null);
                      textareaRef.current?.focus();
                    }
                  }}
                  placeholder="https://example.com"
                  className="w-56 rounded bg-zinc-800 px-2 py-1 text-xs text-white placeholder:text-zinc-400 outline-none ring-1 ring-zinc-700 focus:ring-indigo-500"
                />
                <button
                  type="button"
                  onMouseDown={(e) => e.preventDefault()}
                  onClick={applyLink}
                  className="rounded bg-indigo-600 px-2 py-1 text-xs font-medium text-white hover:bg-indigo-500"
                >
                  Apply
                </button>
                <button
                  type="button"
                  onMouseDown={(e) => e.preventDefault()}
                  onClick={() => {
                    setLinkMode(false);
                    setLinkError(null);
                    textareaRef.current?.focus();
                  }}
                  className="rounded px-1.5 py-1 text-xs text-zinc-400 hover:text-white"
                >
                  ✕
                </button>
              </div>
              {linkError && <p className="text-[11px] text-red-400">{linkError}</p>}
            </div>
          ) : (
            <div className="flex items-center gap-0.5">
              <button
                type="button"
                title="Bold (Ctrl+B)"
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => applyWrap("**", "**")}
                className="rounded px-2.5 py-1 text-xs font-bold hover:bg-zinc-700"
              >
                B
              </button>
              <button
                type="button"
                title="Italic (Ctrl+I)"
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => applyWrap("*", "*")}
                className="rounded px-2.5 py-1 font-serif text-xs italic hover:bg-zinc-700"
              >
                I
              </button>
              <button
                type="button"
                title="Underline (Ctrl+U)"
                onMouseDown={(e) => e.preventDefault()}
                onClick={() => applyWrap("<u>", "</u>")}
                className="rounded px-2.5 py-1 text-xs underline underline-offset-2 hover:bg-zinc-700"
              >
                U
              </button>
              <span className="mx-0.5 h-4 w-px bg-zinc-700" aria-hidden="true" />
              <button
                type="button"
                title="Add link (Ctrl+K)"
                onMouseDown={(e) => e.preventDefault()}
                onClick={openLinkEditor}
                className="flex items-center gap-1 rounded px-2 py-1 text-xs text-indigo-300 hover:bg-zinc-700 hover:text-white"
              >
                <svg className="h-3.5 w-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
                  <path
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    strokeWidth={2}
                    d="M13.828 10.172a4 4 0 00-5.656 0l-4 4a4 4 0 105.656 5.656l1.102-1.101m-.758-4.899a4 4 0 005.656 0l4-4a4 4 0 00-5.656-5.656l-1.1 1.1"
                  />
                </svg>
                Link
              </button>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
