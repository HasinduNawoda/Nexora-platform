import type { ContentBlock, ReadingFontSize } from "../types";
import { useReaderSettings } from "../lib/readerSettings";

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
                {block.text}
              </h3>
            );
          case "paragraph":
            return (
              <p key={block.id} className={`text-slate-700 ${PARAGRAPH_SIZE_CLASS[readingFontSize]}`}>
                {block.text}
              </p>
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
