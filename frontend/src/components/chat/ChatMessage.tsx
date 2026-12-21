"use client";

import type { ReactNode } from "react";
import { useTranslations } from "next-intl";

import { Link } from "@/i18n/navigation";
import type { ChatMessageItem } from "@/lib/chat";

const INLINE_PATTERN = /(\*\*[^*]+\*\*|\[[^\]]+\]\([^)]+\))/g;
const LINK_PATTERN = /^\[([^\]]+)\]\(([^)]+)\)$/;

/** Render bold và link nội bộ an toàn (không render HTML thô). */
function renderInline(text: string, keyPrefix: string): ReactNode[] {
  const nodes: ReactNode[] = [];
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  let index = 0;
  INLINE_PATTERN.lastIndex = 0;

  while ((match = INLINE_PATTERN.exec(text)) !== null) {
    if (match.index > lastIndex) {
      nodes.push(text.slice(lastIndex, match.index));
    }
    const token = match[0];
    if (token.startsWith("**")) {
      nodes.push(<strong key={`${keyPrefix}-b-${index++}`}>{token.slice(2, -2)}</strong>);
    } else {
      const linkMatch = token.match(LINK_PATTERN);
      const href = linkMatch?.[2]?.trim() ?? "";
      if (linkMatch && href.startsWith("/") && !href.startsWith("//")) {
        nodes.push(
          <Link
            key={`${keyPrefix}-l-${index++}`}
            href={href}
            className="font-medium text-primary underline underline-offset-2 hover:text-primary-container"
          >
            {linkMatch[1]}
          </Link>,
        );
      } else {
        nodes.push(token);
      }
    }
    lastIndex = INLINE_PATTERN.lastIndex;
  }

  if (lastIndex < text.length) {
    nodes.push(text.slice(lastIndex));
  }
  return nodes;
}

function ChatAnswerText({ text }: { text: string }) {
  const blocks: Array<{ type: "ul" | "p"; items: string[] }> = [];
  let currentList: string[] = [];
  const flushList = () => {
    if (currentList.length) {
      blocks.push({ type: "ul", items: currentList });
      currentList = [];
    }
  };

  for (const raw of text.split("\n")) {
    const line = raw.trim();
    if (!line) {
      flushList();
      continue;
    }
    if (/^(?:[-•]\s+|\*\s+)/.test(line)) {
      currentList.push(line.replace(/^(?:[-•]\s+|\*\s+)/, ""));
    } else {
      flushList();
      blocks.push({ type: "p", items: [line] });
    }
  }
  flushList();

  return (
    <div className="space-y-1.5">
      {blocks.map((block, blockIndex) =>
        block.type === "ul" ? (
          <ul key={blockIndex} className="list-disc space-y-1 pl-4">
            {block.items.map((item, itemIndex) => (
              <li key={itemIndex}>{renderInline(item, `${blockIndex}-${itemIndex}`)}</li>
            ))}
          </ul>
        ) : (
          <p key={blockIndex}>{renderInline(block.items[0], String(blockIndex))}</p>
        ),
      )}
    </div>
  );
}

export function ChatMessage({ message }: { message: ChatMessageItem }) {
  const t = useTranslations("chat");
  const isUser = message.role === "user";

  return (
    <div className={`flex flex-col ${isUser ? "items-end" : "items-start"}`}>
      <span className="mb-1 px-1 text-label-sm text-secondary">
        {isUser ? t("youLabel") : t("assistantLabel")}
      </span>
      <div
        className={
          isUser
            ? "max-w-[85%] rounded-2xl rounded-br-sm bg-primary px-3.5 py-2 text-body-sm text-on-primary shadow-sm"
            : "max-w-[90%] rounded-2xl rounded-bl-sm border border-outline-variant bg-surface-container-lowest px-3.5 py-2 text-body-sm text-on-surface shadow-card"
        }
      >
        {isUser ? (
          <p className="whitespace-pre-wrap break-words">{message.content}</p>
        ) : (
          <div className="break-words" aria-busy={message.streaming ? true : undefined}>
            <ChatAnswerText text={message.content} />
            {message.streaming ? (
              <span
                aria-hidden="true"
                className="ml-0.5 inline-block h-3.5 w-1.5 animate-pulse rounded-sm bg-primary align-middle"
              />
            ) : null}
          </div>
        )}
      </div>
      {!isUser && message.citations && message.citations.length > 0 ? (
        <div className="mt-1.5 max-w-[90%] px-1">
          <p className="text-label-sm uppercase tracking-wide text-secondary">
            {t("sources")}
          </p>
          <ul className="mt-1 flex flex-wrap gap-1.5">
            {message.citations.map((citation) => (
              <li key={`${message.id}-${citation.id}`}>
                <Link
                  href={citation.url}
                  className="inline-flex max-w-full items-center rounded-full border border-outline-variant bg-surface-container px-2.5 py-0.5 text-label-sm font-medium text-primary transition-colors hover:bg-surface-container-high"
                >
                  <span className="truncate">{citation.title}</span>
                </Link>
              </li>
            ))}
          </ul>
        </div>
      ) : null}
    </div>
  );
}
