import type { ReactNode } from "react";

const MAX_INLINE_DEPTH = 4;

export function isSafeLinkUrl(raw: string): boolean {
  const trimmed = raw.trim();
  if (!trimmed) return false;
  if (trimmed.startsWith("/") && !trimmed.startsWith("//")) return true;
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === "https:" || parsed.protocol === "http:" || parsed.protocol === "mailto:";
  } catch {
    return false;
  }
}

const LINK_CLASS =
  "font-medium text-indigo-600 underline decoration-indigo-300 underline-offset-2 transition-colors hover:text-indigo-800 hover:decoration-indigo-600 break-words";

/**
 * Parses inline markdown/rich-text syntax into safe React nodes (no dangerouslySetInnerHTML).
 * Supports: [label](url), **bold**, *italic*, <u>underline</u>, `code`, and bare http(s) URLs.
 */
export function renderInline(text: string, keyPrefix = "rt", depth = 0): ReactNode[] {
  if (!text || depth >= MAX_INLINE_DEPTH) {
    return [text];
  }

  const nodes: ReactNode[] = [];
  let cursor = 0;
  let tokenIdx = 0;

  // Match in priority order:
  // 1. Markdown link: [label](url)
  // 2. Underline tag: <u>...</u>
  // 3. Bold: **...**
  // 4. Inline code: `...`
  // 5. Italic: *...*
  // 6. Bare URL: https://... or http://...
  const pattern =
    /(\[([^\]]+)\]\(([^)\s]+)\)|<u>([\s\S]*?)<\/u>|\*\*([\s\S]+?)\*\*|`([^`]+)`|\*([^*]+?)\*|https?:\/\/[^\s<>()]+)/g;

  let match: RegExpExecArray | null;
  while ((match = pattern.exec(text)) !== null) {
    const start = match.index;
    if (start > cursor) {
      nodes.push(text.slice(cursor, start));
    }

    const k = `${keyPrefix}-${tokenIdx++}`;

    if (match[2] !== undefined && match[3] !== undefined) {
      const label = match[2];
      const url = match[3];
      if (isSafeLinkUrl(url)) {
        const external = /^https?:\/\//i.test(url);
        nodes.push(
          <a
            key={k}
            href={url}
            className={LINK_CLASS}
            {...(external ? { target: "_blank", rel: "noopener noreferrer" } : {})}
          >
            {renderInline(label, k, depth + 1)}
          </a>
        );
      } else {
        nodes.push(match[0]);
      }
    } else if (match[4] !== undefined) {
      nodes.push(
        <u key={k} className="underline underline-offset-2">
          {renderInline(match[4], k, depth + 1)}
        </u>
      );
    } else if (match[5] !== undefined) {
      nodes.push(
        <strong key={k} className="font-semibold text-[#0B0F1A]">
          {renderInline(match[5], k, depth + 1)}
        </strong>
      );
    } else if (match[6] !== undefined) {
      nodes.push(
        <code key={k} className="rounded bg-slate-100 px-1.5 py-0.5 font-mono text-[0.88em] text-slate-800">
          {match[6]}
        </code>
      );
    } else if (match[7] !== undefined) {
      nodes.push(
        <em key={k} className="italic">
          {renderInline(match[7], k, depth + 1)}
        </em>
      );
    } else {
      // Bare URL — trim trailing sentence punctuation like .,;:!?
      let url = match[0];
      let trailing = "";
      while (url.length > 0 && /[.,;:!?]/.test(url[url.length - 1])) {
        trailing = url[url.length - 1] + trailing;
        url = url.slice(0, -1);
      }
      if (isSafeLinkUrl(url)) {
        nodes.push(
          <a key={k} href={url} target="_blank" rel="noopener noreferrer" className={LINK_CLASS}>
            {url}
          </a>
        );
        if (trailing) nodes.push(trailing);
      } else {
        nodes.push(match[0]);
      }
    }

    cursor = pattern.lastIndex;
  }

  if (cursor < text.length) {
    nodes.push(text.slice(cursor));
  }

  return nodes;
}
