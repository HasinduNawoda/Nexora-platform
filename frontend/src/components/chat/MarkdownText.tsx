import React from "react";

function isSafeHref(url: string): boolean {
  const lower = url.trim().toLowerCase();
  return lower.startsWith("https://") || lower.startsWith("http://");
}

function renderInline(text: string): React.ReactNode[] {
  // Supports **bold**, *italic*, `code`, and [label](https://...) safely without dangerouslySetInnerHTML.
  const tokenRegex = /(\*\*[^*]+\*\*|\*[^*\n]+\*|`[^`]+`|\[[^\]]+\]\(https?:\/\/[^)\s]+\))/g;
  const parts = text.split(tokenRegex);

  return parts.map((part, idx) => {
    if (part.startsWith("**") && part.endsWith("**") && part.length > 4) {
      return (
        <strong key={idx} className="font-semibold text-white">
          {part.slice(2, -2)}
        </strong>
      );
    }
    if (part.startsWith("*") && part.endsWith("*") && part.length > 2) {
      return (
        <em key={idx} className="italic text-slate-100">
          {part.slice(1, -1)}
        </em>
      );
    }
    if (part.startsWith("`") && part.endsWith("`") && part.length > 2) {
      return (
        <code
          key={idx}
          className="rounded border border-slate-700/80 bg-slate-800/90 px-1.5 py-0.5 font-mono text-[12px] text-sky-300"
        >
          {part.slice(1, -1)}
        </code>
      );
    }
    const linkMatch = part.match(/^\[([^\]]+)\]\((https?:\/\/[^)\s]+)\)$/);
    if (linkMatch && isSafeHref(linkMatch[2])) {
      return (
        <a
          key={idx}
          href={linkMatch[2]}
          target="_blank"
          rel="noopener noreferrer"
          className="break-all font-medium text-sky-400 underline decoration-sky-400/40 underline-offset-2 hover:text-sky-300"
        >
          {linkMatch[1]}
        </a>
      );
    }
    return <React.Fragment key={idx}>{part}</React.Fragment>;
  });
}

export default function MarkdownText({ text }: { text: string }) {
  const lines = text.split(/\r?\n/);
  const elements: React.ReactNode[] = [];
  let listItems: string[] = [];

  const flushList = (keyPrefix: number) => {
    if (listItems.length === 0) return;
    elements.push(
      <ul key={`list-${keyPrefix}`} className="my-1.5 list-disc space-y-1 pl-5 text-slate-200">
        {listItems.map((item, i) => (
          <li key={i} className="leading-relaxed break-words">
            {renderInline(item)}
          </li>
        ))}
      </ul>
    );
    listItems = [];
  };

  lines.forEach((rawLine, index) => {
    const line = rawLine.trimEnd();
    const bulletMatch = line.match(/^\s*[-*]\s+(.*)$/);
    const orderedMatch = line.match(/^\s*\d+\.\s+(.*)$/);

    if (bulletMatch) {
      listItems.push(bulletMatch[1]);
      return;
    }
    if (orderedMatch) {
      listItems.push(orderedMatch[1]);
      return;
    }

    flushList(index);

    if (!line.trim()) {
      return;
    }

    if (line.startsWith("### ")) {
      elements.push(
        <h4 key={index} className="mt-2 mb-1 font-display text-sm font-bold text-white break-words">
          {renderInline(line.slice(4))}
        </h4>
      );
      return;
    }

    elements.push(
      <p key={index} className="leading-relaxed text-slate-200 break-words">
        {renderInline(line)}
      </p>
    );
  });

  flushList(lines.length);

  return <div className="min-w-0 space-y-2 text-[13.5px] sm:text-sm">{elements}</div>;
}
