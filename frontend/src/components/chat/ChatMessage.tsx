"use client";

import { useTranslations } from "next-intl";

import { RichText } from "@/components/RichText";
import { Link } from "@/i18n/navigation";
import type { ChatMessageItem } from "@/lib/chat";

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
          <div className="break-words [&_p]:text-body-sm [&_p]:text-on-surface [&_ul]:text-on-surface">
            <RichText text={message.content} />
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
