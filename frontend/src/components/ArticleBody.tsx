import type { ReactNode } from "react";
import type { ContentBlock, ReadingFontSize } from "../types";
import { useReaderSettings } from "../lib/readerSettings";
import { renderInline } from "../lib/richText";

function renderLinesWithBreaks(lines: string[], keyPrefix: string): ReactNode[] {
  const out: ReactNode[] = [];
  lines.forEach((line, i) => {
    if (i > 0) out.push(<br key={`${keyPrefix}-br-${i}`} />);
    out.push(...renderInline(line, `${keyPrefix}-l${i}`));
  });
  return out;
}

/**
 * Renders multi-line paragraph block content with support for Markdown headings,
 * ordered/unordered lists, blockquotes, line breaks, and inline formatting/links.
 */
function RichTextBody({ text, paragraphClassName }: { text: string; paragraphClassName: string }) {
  const lines = text.replace(/\r\n?/g, "\n").split("\n");
  const elements: ReactNode[] = [];
  let i = 0;
  let blockIdx = 0;

  while (i < lines.length) {
    const line = lines[i];
    const trimmed = line.trim();

    if (!trimmed) {
      i++;
      continue;
    }

    const headingMatch = trimmed.match(/^(#{1,4})\s+(.+)$/);
    if (headingMatch) {
      const level = headingMatch[1].length;
      const content = headingMatch[2];
      const key = `blk-${blockIdx++}`;
      const sizeClass =
        level === 1
          ? "text-xl sm:text-2xl"
          : level === 2
            ? "text-lg sm:text-xl"
            : "text-base sm:text-lg";
      elements.push(
        <h4 key={key} className={`pt-2 font-display font-bold text-[#0B0F1A] ${sizeClass}`}>
          {renderInline(content, key)}
        </h4>
      );
      i++;
      continue;
    }

    const orderedMatch = trimmed.match(/^(\d+)\.\s+(.*)$/);
    if (orderedMatch) {
      const startNum = Number(orderedMatch[1]);
      const items: string[] = [];
      while (i < lines.length) {
        const curMatch = lines[i].trim().match(/^\d+\.\s+(.*)$/);
        if (curMatch) {
          items.push(curMatch[1]);
          i++;
          continue;
        }
        if (!lines[i].trim()) {
          let lookahead = i + 1;
          while (lookahead < lines.length && !lines[lookahead].trim()) {
            lookahead++;
          }
          if (lookahead < lines.length && /^\d+\.\s+/.test(lines[lookahead].trim())) {
            i = lookahead;
            continue;
          }
        }
        break;
      }
      const key = `blk-${blockIdx++}`;
      elements.push(
        <ol
          key={key}
          start={startNum !== 1 ? startNum : undefined}
          className={`list-decimal space-y-1.5 pl-6 text-slate-700 ${paragraphClassName}`}
        >
          {items.map((item, idx) => (
            <li key={`${key}-li-${idx}`}>{renderInline(item, `${key}-li-${idx}`)}</li>
          ))}
        </ol>
      );
      continue;
    }

    if (/^[-*]\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length) {
        const curTrimmed = lines[i].trim();
        if (/^[-*]\s+/.test(curTrimmed)) {
          items.push(curTrimmed.replace(/^[-*]\s+/, ""));
          i++;
          continue;
        }
        if (!curTrimmed) {
          let lookahead = i + 1;
          while (lookahead < lines.length && !lines[lookahead].trim()) {
            lookahead++;
          }
          if (lookahead < lines.length && /^[-*]\s+/.test(lines[lookahead].trim())) {
            i = lookahead;
            continue;
          }
        }
        break;
      }
      const key = `blk-${blockIdx++}`;
      elements.push(
        <ul key={key} className={`list-disc space-y-1.5 pl-6 text-slate-700 ${paragraphClassName}`}>
          {items.map((item, idx) => (
            <li key={`${key}-li-${idx}`}>{renderInline(item, `${key}-li-${idx}`)}</li>
          ))}
        </ul>
      );
      continue;
    }

    if (trimmed.startsWith("> ")) {
      const quoteLines: string[] = [];
      while (i < lines.length && lines[i].trim().startsWith("> ")) {
        quoteLines.push(lines[i].trim().slice(2));
        i++;
      }
      const key = `blk-${blockIdx++}`;
      elements.push(
        <blockquote
          key={key}
          className={`border-l-2 border-indigo-400 pl-4 italic text-slate-600 ${paragraphClassName}`}
        >
          {renderLinesWithBreaks(quoteLines, key)}
        </blockquote>
      );
      continue;
    }

    const paraLines: string[] = [];
    while (i < lines.length) {
      const cur = lines[i].trim();
      if (
        !cur ||
        /^(#{1,4})\s+/.test(cur) ||
        /^\d+\.\s+/.test(cur) ||
        /^[-*]\s+/.test(cur) ||
        cur.startsWith("> ")
      ) {
        break;
      }
      paraLines.push(lines[i]);
      i++;
    }
    const key = `blk-${blockIdx++}`;
    elements.push(
      <p key={key} className={`text-slate-700 ${paragraphClassName}`}>
        {renderLinesWithBreaks(paraLines, key)}
      </p>
    );
  }

  return <div className="space-y-3">{elements}</div>;
}

function isSafeMediaUrl(raw?: string): boolean {
  if (!raw) return false;
  const trimmed = raw.trim();
  if ((trimmed.startsWith("/") && !trimmed.startsWith("//")) || trimmed.startsWith("blob:")) return true;
  try {
    const parsed = new URL(trimmed);
    return parsed.protocol === "https:" || parsed.protocol === "http:";
  } catch {
    return false;
  }
}

function isSafeYoutubeEmbedUrl(raw?: string): boolean {
  if (!raw) return false;
  try {
    const parsed = new URL(raw.trim());
    const allowedHost =
      parsed.hostname === "www.youtube.com" ||
      parsed.hostname === "youtube.com" ||
      parsed.hostname === "www.youtube-nocookie.com";
    return parsed.protocol === "https:" && allowedHost && parsed.pathname.startsWith("/embed/");
  } catch {
    return false;
  }
}

const HEADING_SIZE_CLASS: Record<ReadingFontSize, string> = {
  COMPACT: "text-lg",
  STANDARD: "text-xl",
  LARGE: "text-2xl",
};

const PARAGRAPH_SIZE_CLASS: Record<ReadingFontSize, string> = {
  COMPACT: "text-sm leading-relaxed",
  STANDARD: "text-sm leading-relaxed sm:text-base",
  LARGE: "text-base leading-loose sm:text-lg",
};

/** Renders the block-based article body: headings, paragraphs, images, video (upload or YouTube), and audio, in author order. */
export default function ArticleBody({ blocks }: { blocks: ContentBlock[] }) {
  const { readingFontSize } = useReaderSettings();

  if (!blocks || blocks.length === 0) {
    return <p className="text-sm text-slate-400 italic">No content yet.</p>;
  }

  return (
    <div className="space-y-5">
      {blocks.map((block) => {
        switch (block.type) {
          case "heading":
            return (
              <h3 key={block.id} className={`font-display font-bold text-[#0B0F1A] ${HEADING_SIZE_CLASS[readingFontSize]}`}>
                {renderInline(block.text, `h-${block.id}`)}
              </h3>
            );
          case "paragraph":
            return (
              <RichTextBody
                key={block.id}
                text={block.text}
                paragraphClassName={PARAGRAPH_SIZE_CLASS[readingFontSize]}
              />
            );
          case "image":
            if (!isSafeMediaUrl(block.url)) return null;
            return (
              <figure key={block.id}>
                <img src={block.url} alt={block.caption || ""} className="w-full rounded-lg object-cover" />
                {block.caption && (
                  <figcaption className="mt-1.5 text-center font-mono text-xs text-slate-400">{block.caption}</figcaption>
                )}
              </figure>
            );
          case "video":
            return (
              <figure key={block.id}>
                {block.source === "youtube" ? (
                  isSafeYoutubeEmbedUrl(block.url) ? (
                    <div className="aspect-video w-full overflow-hidden rounded-lg">
                      <iframe
                        src={block.url}
                        title={block.caption || "Embedded video"}
                        className="h-full w-full"
                        allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture"
                        sandbox="allow-scripts allow-same-origin allow-presentation"
                        allowFullScreen
                      />
                    </div>
                  ) : null
                ) : isSafeMediaUrl(block.url) ? (
                  <video src={block.url} controls className="w-full rounded-lg" />
                ) : null}
                {block.caption && (
                  <figcaption className="mt-1.5 text-center font-mono text-xs text-slate-400">{block.caption}</figcaption>
                )}
              </figure>
            );
          case "audio":
            if (!isSafeMediaUrl(block.url)) return null;
            return (
              <figure key={block.id}>
                <audio src={block.url} controls className="w-full" />
                {block.caption && (
                  <figcaption className="mt-1.5 font-mono text-xs text-slate-400">{block.caption}</figcaption>
                )}
              </figure>
            );
          default:
            return null;
        }
      })}
    </div>
  );
}
