import { useCallback, useEffect, useRef, useState } from "react";
import { Link, useLocation } from "react-router-dom";
import { AnimatePresence, motion } from "framer-motion";
import EmaMascot from "./EmaMascot";
import HighlightAskPill from "./HighlightAskPill";
import MarkdownText from "./MarkdownText";
import { sendChatMessage } from "../../lib/chatApi";
import { useAuthSession } from "../../lib/auth";
import { useReaderSettings } from "../../lib/readerSettings";
import { recordUserEvent } from "../../lib/userApi";
import { useEma } from "../../lib/useEma";
import type { ChatMessage, ChatSource } from "../../types";

const DEFAULT_POS = { x: 24, y: 96 };
const VIEWPORT_PADDING = 12;
const MIN_PANEL_WIDTH = 340;

function getDefaultPanelDimensions(expanded: boolean, vw?: number, vh?: number) {
  const width = vw ?? (typeof window !== "undefined" ? window.innerWidth : 1280);
  const height = vh ?? (typeof window !== "undefined" ? window.innerHeight : 800);

  if (expanded) {
    return {
      width: Math.min(width * 0.94, 1040),
      height: Math.min(height * 0.88, height - VIEWPORT_PADDING * 2),
    };
  }
  return {
    width: Math.min(width * 0.92, 680),
    height: Math.min(720, height - 100),
  };
}

function getEffectiveWidth(expanded: boolean, customWidth: number | null, vw?: number, vh?: number) {
  const viewportW = vw ?? (typeof window !== "undefined" ? window.innerWidth : 1280);
  const maxAllowed = Math.max(280, viewportW - VIEWPORT_PADDING * 2);
  const minAllowed = Math.min(MIN_PANEL_WIDTH, maxAllowed);
  const raw = customWidth ?? getDefaultPanelDimensions(expanded, viewportW, vh).width;
  return Math.min(Math.max(raw, minAllowed), maxAllowed);
}

function clampPosition(
  x: number,
  y: number,
  expanded: boolean,
  customWidth: number | null,
  vw?: number,
  vh?: number
) {
  const viewportW = vw ?? (typeof window !== "undefined" ? window.innerWidth : 1280);
  const viewportH = vh ?? (typeof window !== "undefined" ? window.innerHeight : 800);
  const width = getEffectiveWidth(expanded, customWidth, viewportW, viewportH);
  const { height } = getDefaultPanelDimensions(expanded, viewportW, viewportH);

  const maxX = Math.max(VIEWPORT_PADDING, viewportW - width - VIEWPORT_PADDING);
  const maxY = Math.max(VIEWPORT_PADDING, viewportH - height - VIEWPORT_PADDING);

  return {
    x: Math.min(Math.max(x, VIEWPORT_PADDING), maxX),
    y: Math.min(Math.max(y, VIEWPORT_PADDING), maxY),
  };
}

function truncateText(text: string, maxLen: number): string {
  const cleaned = text.replace(/\s+/g, " ").trim();
  if (cleaned.length <= maxLen) return cleaned;
  return `${cleaned.slice(0, maxLen)}…`;
}

export default function EmaChatWidget() {
  const location = useLocation();
  const isHiddenRoute =
    location.pathname.startsWith("/admin") ||
    location.pathname === "/login" ||
    location.pathname === "/register";
  const { session } = useAuthSession();

  const {
    isOpen,
    toggleChat,
    closeChat,
    activeArticle,
    attachedQuote,
    setAttachedQuote,
    messages,
    setMessages,
    resetConversation,
  } = useEma();
  const readerSettings = useReaderSettings();

  const [isExpanded, setIsExpanded] = useState(false);
  const [viewport, setViewport] = useState(() => ({
    vw: typeof window !== "undefined" ? window.innerWidth : 1280,
    vh: typeof window !== "undefined" ? window.innerHeight : 800,
  }));
  const [customWidth, setCustomWidth] = useState<number | null>(null);
  const [position, setPosition] = useState(() =>
    clampPosition(DEFAULT_POS.x, DEFAULT_POS.y, false, null)
  );
  const [isDragging, setIsDragging] = useState(false);
  const [isResizing, setIsResizing] = useState(false);
  const [input, setInput] = useState("");
  const [isSending, setIsSending] = useState(false);

  const dragStateRef = useRef<{
    pointerId: number;
    startX: number;
    startY: number;
    originX: number;
    originY: number;
  } | null>(null);

  const resizeStateRef = useRef<{
    pointerId: number;
    edge: "left" | "right";
    startClientX: number;
    startWidth: number;
    startPosX: number;
  } | null>(null);

  const inputRef = useRef<HTMLInputElement>(null);
  const messagesAreaRef = useRef<HTMLDivElement>(null);
  const messagesEndRef = useRef<HTMLDivElement>(null);
  const abortControllerRef = useRef<AbortController | null>(null);
  const sessionGenerationRef = useRef(0);
  const prevArticleSlugRef = useRef<string | undefined>(activeArticle?.slug);

  // Cancel any in-flight request if the user navigates to a different article mid-response.
  useEffect(() => {
    if (prevArticleSlugRef.current !== activeArticle?.slug) {
      prevArticleSlugRef.current = activeArticle?.slug;
      if (abortControllerRef.current) {
        sessionGenerationRef.current += 1;
        abortControllerRef.current.abort();
        abortControllerRef.current = null;
        setIsSending(false);
      }
    }
  }, [activeArticle?.slug]);

  const handleResetConversation = useCallback(() => {
    sessionGenerationRef.current += 1;
    abortControllerRef.current?.abort();
    abortControllerRef.current = null;
    setIsSending(false);
    resetConversation();
  }, [resetConversation]);

  useEffect(() => {
    return () => {
      abortControllerRef.current?.abort();
    };
  }, []);

  const resetPositionAndSize = useCallback(() => {
    setCustomWidth(null);
    setPosition(clampPosition(DEFAULT_POS.x, DEFAULT_POS.y, isExpanded, null));
  }, [isExpanded]);

  const handleToggleExpand = useCallback(() => {
    setIsExpanded((prev) => {
      const next = !prev;
      setCustomWidth(null);
      setPosition((pos) => clampPosition(pos.x, pos.y, next, null));
      return next;
    });
  }, []);

  // Clamp position & custom width whenever viewport size or expanded state changes.
  useEffect(() => {
    setCustomWidth((prevWidth) =>
      prevWidth !== null
        ? getEffectiveWidth(isExpanded, prevWidth, viewport.vw, viewport.vh)
        : null
    );
    setPosition((prev) =>
      clampPosition(prev.x, prev.y, isExpanded, customWidth, viewport.vw, viewport.vh)
    );
  }, [isExpanded, customWidth, viewport.vw, viewport.vh]);

  useEffect(() => {
    const onResize = () => {
      setViewport({ vw: window.innerWidth, vh: window.innerHeight });
    };
    window.addEventListener("resize", onResize);
    return () => window.removeEventListener("resize", onResize);
  }, []);

  // Focus input when opening or attaching a highlighted quote.
  useEffect(() => {
    if (!isOpen) return;
    const timer = window.setTimeout(() => {
      inputRef.current?.focus();
    }, 150);
    return () => window.clearTimeout(timer);
  }, [isOpen, attachedQuote]);

  // Auto-scroll to latest message.
  useEffect(() => {
    messagesEndRef.current?.scrollIntoView({ behavior: "smooth" });
  }, [messages, isSending, isOpen]);

  const handleHeaderPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    const target = e.target as HTMLElement | null;
    if (target?.closest("button, input, a, [data-no-drag='true']")) {
      return;
    }
    e.currentTarget.setPointerCapture(e.pointerId);
    dragStateRef.current = {
      pointerId: e.pointerId,
      startX: e.clientX,
      startY: e.clientY,
      originX: position.x,
      originY: position.y,
    };
    setIsDragging(true);
  };

  const handleHeaderPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    const drag = dragStateRef.current;
    if (!drag || drag.pointerId !== e.pointerId) return;
    const nextX = drag.originX + (e.clientX - drag.startX);
    const nextY = drag.originY + (e.clientY - drag.startY);
    setPosition(clampPosition(nextX, nextY, isExpanded, customWidth));
  };

  const handleHeaderPointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    const drag = dragStateRef.current;
    if (!drag || drag.pointerId !== e.pointerId) return;
    if (e.currentTarget.hasPointerCapture(e.pointerId)) {
      e.currentTarget.releasePointerCapture(e.pointerId);
    }
    dragStateRef.current = null;
    setIsDragging(false);
  };

  const handleResizePointerDown =
    (edge: "left" | "right") => (e: React.PointerEvent<HTMLDivElement>) => {
      e.stopPropagation();
      e.currentTarget.setPointerCapture(e.pointerId);
      resizeStateRef.current = {
        pointerId: e.pointerId,
        edge,
        startClientX: e.clientX,
        startWidth: getEffectiveWidth(isExpanded, customWidth),
        startPosX: position.x,
      };
      setIsResizing(true);
    };

  const handleResizePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    const resize = resizeStateRef.current;
    if (!resize || resize.pointerId !== e.pointerId) return;

    const vw = window.innerWidth;
    const minW = Math.min(MIN_PANEL_WIDTH, Math.max(280, vw - VIEWPORT_PADDING * 2));
    const delta = e.clientX - resize.startClientX;

    if (resize.edge === "right") {
      const maxW = Math.max(minW, vw - resize.startPosX - VIEWPORT_PADDING);
      const nextWidth = Math.min(Math.max(resize.startWidth + delta, minW), maxW);
      setCustomWidth(nextWidth);
    } else {
      const rightEdge = resize.startPosX + resize.startWidth;
      const maxW = Math.max(minW, rightEdge - VIEWPORT_PADDING);
      const nextWidth = Math.min(Math.max(resize.startWidth - delta, minW), maxW);
      const nextX = rightEdge - nextWidth;
      setCustomWidth(nextWidth);
      setPosition((prev) => ({ ...prev, x: nextX }));
    }
  };

  const handleResizePointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    const resize = resizeStateRef.current;
    if (!resize || resize.pointerId !== e.pointerId) return;
    if (e.currentTarget.hasPointerCapture(e.pointerId)) {
      e.currentTarget.releasePointerCapture(e.pointerId);
    }
    resizeStateRef.current = null;
    setIsResizing(false);
  };

  const sendMessage = useCallback(
    async (rawText: string, explicitQuote?: string) => {
      const trimmed = rawText.trim().slice(0, 1500);
      if (!trimmed || isSending) return;

      const rawQuote = explicitQuote ?? attachedQuote ?? undefined;
      const quoteToSend = rawQuote ? rawQuote.trim().slice(0, 2000) : undefined;
      const historyPayload = messages
        .filter((m) => !m.isError)
        .slice(-10)
        .map((m) => ({ role: m.role, text: m.text.slice(0, 1000) }));

      const userMsg: ChatMessage = {
        id: crypto.randomUUID(),
        role: "user",
        text: trimmed,
        highlightedText: quoteToSend,
      };

      setMessages((prev) => [...prev, userMsg].slice(-50));
      setInput("");
      setAttachedQuote(null);
      setIsSending(true);

      if (session?.role === "USER" && activeArticle?.id) {
        void recordUserEvent({
          articleId: activeArticle.id,
          eventType: "ASK_EMA",
        }).catch(() => {});
      }

      const requestGen = sessionGenerationRef.current;
      abortControllerRef.current?.abort();
      const controller = new AbortController();
      abortControllerRef.current = controller;

      try {
        const res = await sendChatMessage(
          {
            message: trimmed,
            articleSlug: activeArticle?.slug,
            highlightedText: quoteToSend,
            history: historyPayload,
          },
          controller.signal
        );

        if (sessionGenerationRef.current !== requestGen) return;

        const assistantMsg: ChatMessage = {
          id: crypto.randomUUID(),
          role: "assistant",
          text: res.reply,
          sources: res.sources,
        };
        setMessages((prev) => [...prev, assistantMsg].slice(-50));
      } catch (err) {
        if (controller.signal.aborted || sessionGenerationRef.current !== requestGen) {
          return;
        }
        const errText =
          err instanceof Error && err.message
            ? err.message
            : "I am having trouble connecting right now. Please try asking your question again.";
        setMessages((prev) => [
          ...prev,
          {
            id: crypto.randomUUID(),
            role: "assistant",
            text: errText,
            isError: true,
          },
        ]);
      } finally {
        if (sessionGenerationRef.current === requestGen) {
          setIsSending(false);
        }
      }
    },
    [activeArticle?.id, activeArticle?.slug, attachedQuote, isSending, messages, session?.role, setAttachedQuote, setMessages]
  );

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    void sendMessage(input);
  };

  if (isHiddenRoute || !readerSettings.emaWidgetEnabled) {
    return null;
  }

  const panelWidth = getEffectiveWidth(isExpanded, customWidth, viewport.vw, viewport.vh);

  const greetingText = activeArticle
    ? `Hi! I'm Ema, your reading assistant. Ask me anything about "${activeArticle.title}", other Nexora stories, or any topic beyond.`
    : "Hi! I'm Ema, your assistant. Ask me about Nexora's articles or any question — I'll cite where every answer comes from.";

  const subtitleText = attachedQuote
    ? `Attached: "${truncateText(attachedQuote, 42)}"`
    : activeArticle
      ? `Reading: ${truncateText(activeArticle.title, 44)}`
      : "Ready for queries";

  const quickSuggestions = activeArticle
    ? ["Summarize this article", "Why does this matter in AI/tech?", "What are the key takeaways?"]
    : ["What's trending in AI right now?", "Summarize recent Nexora stories", "Explain multimodal AI agents"];

  return (
    <>
      {/* Bottom-left floating mascot trigger */}
      <motion.button
        type="button"
        onClick={toggleChat}
        aria-label={isOpen ? "Close Ema AI assistant" : "Open Ema AI assistant"}
        aria-expanded={isOpen}
        whileHover={{ scale: 1.08 }}
        whileTap={{ scale: 0.92 }}
        className="fixed bottom-4 left-4 z-40 cursor-pointer border-0 bg-transparent p-0 focus:outline-none"
      >
        <EmaMascot size={64} isOpen={isOpen} trackCursor={!isOpen} />
      </motion.button>

      {/* Dark Nexora-branded draggable, horizontally resizable floating chat window */}
      <AnimatePresence>
        {isOpen && (
          <motion.section
            key="ema-chat-window"
            aria-label="Ema AI Assistant"
            initial={{ opacity: 0, scale: 0.95 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 0.95 }}
            transition={{ duration: 0.2, ease: "easeOut" }}
            style={{ left: position.x, top: position.y, width: panelWidth }}
            className={`fixed z-50 flex max-w-[calc(100vw-24px)] flex-col overflow-hidden rounded-2xl border border-slate-700/80 bg-[#0B0F1A] text-slate-100 shadow-2xl shadow-black/60 ${
              isExpanded ? "h-[88vh]" : "h-[min(720px,calc(100vh-100px))]"
            } ${isResizing ? "transition-none" : "transition-[width,height] duration-200"} ${
              isDragging || isResizing ? "select-none ring-2 ring-[#3D5AFE]/70" : ""
            }`}
          >
            {/* Left-edge manual horizontal resize handle */}
            <div
              role="separator"
              aria-orientation="vertical"
              aria-label="Resize chat width from left edge"
              title="Drag to resize width"
              onPointerDown={handleResizePointerDown("left")}
              onPointerMove={handleResizePointerMove}
              onPointerUp={handleResizePointerUp}
              onPointerCancel={handleResizePointerUp}
              className="group absolute top-14 bottom-4 left-0 z-20 flex w-2 cursor-ew-resize items-center justify-center"
            >
              <span className="h-10 w-0.5 rounded-full bg-transparent transition-colors group-hover:bg-[#3D5AFE]" />
            </div>

            {/* Right-edge manual horizontal resize handle */}
            <div
              role="separator"
              aria-orientation="vertical"
              aria-label="Resize chat width from right edge"
              title="Drag to resize width"
              onPointerDown={handleResizePointerDown("right")}
              onPointerMove={handleResizePointerMove}
              onPointerUp={handleResizePointerUp}
              onPointerCancel={handleResizePointerUp}
              className="group absolute top-14 right-0 bottom-4 z-20 flex w-2 cursor-ew-resize items-center justify-center"
            >
              <span className="h-10 w-0.5 rounded-full bg-transparent transition-colors group-hover:bg-[#3D5AFE]" />
            </div>

            {/* Draggable Header */}
            <div
              onPointerDown={handleHeaderPointerDown}
              onPointerMove={handleHeaderPointerMove}
              onPointerUp={handleHeaderPointerUp}
              onPointerCancel={handleHeaderPointerUp}
              onDoubleClick={resetPositionAndSize}
              title="Drag to move • Double-click to reset position & width"
              className={`flex items-center justify-between gap-3 border-b border-slate-800 bg-[#0F1629] px-4 py-2.5 ${
                isDragging ? "cursor-grabbing" : "cursor-grab"
              }`}
            >
              {/* Left: Mini mascot + Name + Badge + Status */}
              <div className="flex min-w-0 items-center gap-3">
                <div className="shrink-0">
                  <EmaMascot size={46} isOpen={true} />
                </div>
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-display text-sm font-bold tracking-tight text-white">
                      Ema
                    </span>
                    <span className="rounded-full border border-[#3D5AFE]/40 bg-gradient-to-r from-[#0EA5E9]/20 via-[#3D5AFE]/20 to-[#7C3AED]/20 px-2 py-0.5 font-mono text-[10px] font-medium uppercase tracking-wide text-sky-300">
                      AI Assist
                    </span>
                  </div>
                  <p className="truncate font-mono text-[11px] text-slate-400">{subtitleText}</p>
                </div>
              </div>

              {/* Center: Subtle 6-dot horizontal grip */}
              <div className="hidden sm:flex items-center justify-center text-slate-500" aria-hidden="true">
                <svg width="20" height="12" viewBox="0 0 20 12" fill="currentColor">
                  <circle cx="4" cy="3" r="1.4" />
                  <circle cx="10" cy="3" r="1.4" />
                  <circle cx="16" cy="3" r="1.4" />
                  <circle cx="4" cy="9" r="1.4" />
                  <circle cx="10" cy="9" r="1.4" />
                  <circle cx="16" cy="9" r="1.4" />
                </svg>
              </div>

              {/* Right: Reset position & width, Expand/Collapse, Close */}
              <div className="flex shrink-0 items-center gap-1" data-no-drag="true">
                <button
                  type="button"
                  onClick={resetPositionAndSize}
                  title="Reset position & width"
                  aria-label="Reset window position and width"
                  className="cursor-pointer rounded-lg p-1.5 text-slate-400 transition-colors hover:bg-slate-800 hover:text-white"
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-4 w-4">
                    <path
                      strokeLinecap="round"
                      strokeLinejoin="round"
                      strokeWidth={1.9}
                      d="M4 12a8 8 0 0114.93-4M20 4v4h-4M20 12a8 8 0 01-14.93 4M4 20v-4h4"
                    />
                  </svg>
                </button>
                <button
                  type="button"
                  onClick={handleToggleExpand}
                  title={isExpanded ? "Restore size" : "Expand window"}
                  aria-label={isExpanded ? "Restore size" : "Expand window"}
                  className="cursor-pointer rounded-lg p-1.5 text-slate-400 transition-colors hover:bg-slate-800 hover:text-white"
                >
                  {isExpanded ? (
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-4 w-4">
                      <path
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        strokeWidth={1.9}
                        d="M9 4v5H4M15 20v-5h5M20 9h-5V4M4 15h5v5"
                      />
                    </svg>
                  ) : (
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-4 w-4">
                      <path
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        strokeWidth={1.9}
                        d="M15 3h6v6M9 21H3v-6M21 3l-7 7M3 21l7-7"
                      />
                    </svg>
                  )}
                </button>
                <button
                  type="button"
                  onClick={closeChat}
                  title="Close"
                  aria-label="Close Ema chat"
                  className="cursor-pointer rounded-lg p-1.5 text-slate-400 transition-colors hover:bg-slate-800 hover:text-white"
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-4 w-4">
                    <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={1.9} d="M6 18L18 6M6 6l12 12" />
                  </svg>
                </button>
              </div>
            </div>

            {/* Message List */}
            <div
              ref={messagesAreaRef}
              className="flex-1 space-y-4 overflow-x-hidden overflow-y-auto px-4 py-4 sm:px-5"
            >
              {/* Greeting bubble */}
              <div className="max-w-[88%] rounded-2xl border border-slate-800 bg-black px-4 py-3 text-sm leading-relaxed text-slate-200">
                {greetingText}
              </div>

              {/* Starter chips when session is empty */}
              {messages.length === 0 && (
                <div className="flex flex-wrap gap-2">
                  {quickSuggestions.map((prompt) => (
                    <button
                      key={prompt}
                      type="button"
                      onClick={() => void sendMessage(prompt)}
                      className="cursor-pointer rounded-full border border-slate-700/80 bg-black px-3 py-1.5 text-xs font-medium text-slate-300 transition-colors hover:border-[#3D5AFE]/70 hover:text-sky-300"
                    >
                      {prompt}
                    </button>
                  ))}
                </div>
              )}

              {/* Session messages */}
              {messages.map((msg) =>
                msg.role === "user" ? (
                  <div key={msg.id} className="flex justify-end">
                    <div className="max-w-[85%] min-w-0 space-y-1.5 rounded-2xl bg-gradient-to-br from-[#0EA5E9] via-[#3D5AFE] to-[#7C3AED] px-4 py-2.5 text-sm text-white shadow-md shadow-[#3D5AFE]/20">
                      {msg.highlightedText && (
                        <div className="rounded-lg border border-white/25 bg-black/20 px-2.5 py-1.5 text-xs italic text-sky-50 break-words">
                          “{truncateText(msg.highlightedText, 180)}”
                        </div>
                      )}
                      <p className="whitespace-pre-wrap break-words leading-relaxed">{msg.text}</p>
                    </div>
                  </div>
                ) : (
                  <div key={msg.id} className="flex justify-start">
                    <div
                      className={`max-w-[90%] min-w-0 overflow-hidden rounded-2xl border px-4 py-3 ${
                        msg.isError
                          ? "border-rose-500/40 bg-rose-950/40 text-rose-200"
                          : "border-slate-800 bg-black text-slate-200"
                      }`}
                    >
                      {msg.isError ? (
                        <p className="break-words text-sm leading-relaxed">{msg.text}</p>
                      ) : (
                        <MarkdownText text={msg.text} />
                      )}

                      {msg.sources && msg.sources.length > 0 && (
                        <SourceList sources={msg.sources} />
                      )}
                    </div>
                  </div>
                )
              )}

              {/* Typing indicator */}
              {isSending && (
                <div className="flex justify-start">
                  <div className="inline-flex items-center gap-1.5 rounded-2xl border border-slate-800 bg-black px-4 py-3 text-xs text-slate-400">
                    <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-[#0EA5E9] [animation-delay:-0.2s]" />
                    <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-[#3D5AFE] [animation-delay:-0.1s]" />
                    <span className="h-1.5 w-1.5 animate-bounce rounded-full bg-[#7C3AED]" />
                    <span className="ml-1.5">Ema is thinking…</span>
                  </div>
                </div>
              )}

              <div ref={messagesEndRef} />
            </div>

            {/* Attached Quote Bar + Quick Action Chips */}
            {attachedQuote && (
              <div className="border-t border-slate-800 bg-[#0F1629] px-4 py-2.5">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0 flex-1 border-l-2 border-[#3D5AFE] pl-2.5">
                    <p className="font-mono text-[10px] font-medium uppercase tracking-wider text-sky-300">
                      Highlighted excerpt
                    </p>
                    <p className="line-clamp-2 text-xs text-slate-300">“{attachedQuote}”</p>
                  </div>
                  <button
                    type="button"
                    onClick={() => setAttachedQuote(null)}
                    aria-label="Remove highlighted excerpt"
                    className="cursor-pointer rounded p-1 text-slate-400 hover:bg-slate-800 hover:text-white"
                  >
                    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-3.5 w-3.5">
                      <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M6 18L18 6M6 6l12 12" />
                    </svg>
                  </button>
                </div>
                <div className="mt-2 flex flex-wrap gap-2">
                  <button
                    type="button"
                    disabled={isSending}
                    onClick={() => void sendMessage("Explain this clearly in simple terms.", attachedQuote)}
                    className="cursor-pointer rounded-full border border-[#3D5AFE]/40 bg-[#3D5AFE]/15 px-3 py-1 text-xs font-medium text-sky-200 transition-colors hover:bg-[#3D5AFE]/25 disabled:opacity-50"
                  >
                    Explain
                  </button>
                  <button
                    type="button"
                    disabled={isSending}
                    onClick={() =>
                      void sendMessage(
                        "Verify this and search the web for additional context and sources.",
                        attachedQuote
                      )
                    }
                    className="cursor-pointer rounded-full border border-violet-500/40 bg-violet-500/15 px-3 py-1 text-xs font-medium text-violet-200 transition-colors hover:bg-violet-500/25 disabled:opacity-50"
                  >
                    Verify &amp; Search
                  </button>
                </div>
              </div>
            )}

            {/* Input Footer */}
            <form onSubmit={handleSubmit} className="border-t border-slate-800 bg-[#0F1629] px-4 py-3">
              <div className="flex items-center gap-2">
                {messages.length > 0 && (
                  <button
                    type="button"
                    onClick={handleResetConversation}
                    title="Clear current session chat"
                    aria-label="Clear current session chat"
                    className="shrink-0 cursor-pointer rounded-xl border border-slate-700/80 bg-black px-2.5 py-2.5 font-mono text-xs text-slate-300 transition-colors hover:border-slate-600 hover:text-white"
                  >
                    New
                  </button>
                )}
                <input
                  ref={inputRef}
                  type="text"
                  value={input}
                  onChange={(e) => setInput(e.target.value)}
                  maxLength={1500}
                  placeholder={
                    activeArticle
                      ? "Ask Ema about this article or anything else..."
                      : "Ask Ema about AI, tech news, or anything..."
                  }
                  className="min-w-0 flex-1 rounded-xl border border-slate-700/80 bg-[#0B0F1A] px-3.5 py-2.5 text-sm text-white placeholder-slate-400 outline-none transition-colors focus:border-[#3D5AFE] focus:ring-2 focus:ring-[#3D5AFE]/25"
                />
                <button
                  type="submit"
                  disabled={!input.trim() || isSending}
                  aria-label="Send message"
                  className="flex h-10 w-10 shrink-0 cursor-pointer items-center justify-center rounded-xl bg-gradient-to-br from-[#0EA5E9] via-[#3D5AFE] to-[#7C3AED] text-white shadow-sm transition-opacity hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-40"
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-4 w-4">
                    <path
                      strokeLinecap="round"
                      strokeLinejoin="round"
                      strokeWidth={2}
                      d="M5 12h14M13 5l7 7-7 7"
                    />
                  </svg>
                </button>
              </div>
            </form>
          </motion.section>
        )}
      </AnimatePresence>
      {isOpen && <HighlightAskPill containerRef={messagesAreaRef} />}
    </>
  );
}

function SourceList({ sources }: { sources: ChatSource[] }) {
  return (
    <div className="mt-3 min-w-0 border-t border-slate-800 pt-2.5">
      <p className="mb-1.5 font-mono text-[10px] uppercase tracking-wider text-slate-400">Sources</p>
      <div className="flex min-w-0 flex-wrap gap-1.5">
        {sources.map((src, idx) => {
          const badge =
            src.type === "CURRENT_ARTICLE"
              ? { label: "This article", cls: "bg-[#3D5AFE]/15 text-sky-300 border-[#3D5AFE]/35" }
              : src.type === "NEXORA_ARTICLE"
                ? { label: "Nexora", cls: "bg-violet-500/15 text-violet-300 border-violet-500/35" }
                : { label: "Web", cls: "bg-sky-500/15 text-sky-300 border-sky-500/35" };

          const content = (
            <>
              <span className="shrink-0 font-semibold">{badge.label}:</span>
              <span className="min-w-0 truncate">{src.title}</span>
            </>
          );

          if (src.type === "WEB") {
            let safeWebUrl: string | null = null;
            try {
              const parsed = new URL(src.url);
              if (parsed.protocol === "https:" || parsed.protocol === "http:") {
                safeWebUrl = parsed.href;
              }
            } catch {
              safeWebUrl = null;
            }
            if (!safeWebUrl) {
              return (
                <span
                  key={`${src.url}-${idx}`}
                  title={`${badge.label}: ${src.title}`}
                  className={`inline-flex max-w-full min-w-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] opacity-70 ${badge.cls}`}
                >
                  {content}
                </span>
              );
            }
            return (
              <a
                key={`${src.url}-${idx}`}
                href={safeWebUrl}
                target="_blank"
                rel="noopener noreferrer"
                title={`${badge.label}: ${src.title}`}
                className={`inline-flex max-w-full min-w-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] transition-opacity hover:opacity-85 ${badge.cls}`}
              >
                {content}
              </a>
            );
          }

          return (
            <Link
              key={`${src.url}-${idx}`}
              to={src.url}
              title={`${badge.label}: ${src.title}`}
              className={`inline-flex max-w-full min-w-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[11px] transition-opacity hover:opacity-85 ${badge.cls}`}
            >
              {content}
            </Link>
          );
        })}
      </div>
    </div>
  );
}
