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
      <span className="mb-1 px-1 text-[11px] font-medium text-slate-400">
        {isUser ? t("youLabel") : t("assistantLabel")}
      </span>
      <div
        className={
          isUser
            ? "max-w-[85%] rounded-2xl rounded-br-sm bg-blue-600 px-3.5 py-2 text-sm text-white shadow-sm"
            : "max-w-[90%] rounded-2xl rounded-bl-sm border border-slate-200 bg-white px-3.5 py-2 text-sm text-slate-700 shadow-sm"
        }
      >
        {isUser ? (
          <p className="whitespace-pre-wrap break-words">{message.content}</p>
        ) : (
          <div className="break-words [&_p]:text-slate-700 [&_ul]:text-slate-700">
            <RichText text={message.content} />
          </div>
        )}
      </div>
      {!isUser && message.citations && message.citations.length > 0 ? (
        <div className="mt-1.5 max-w-[90%] px-1">
          <p className="text-[11px] font-medium uppercase tracking-wide text-slate-400">
            {t("sources")}
          </p>
          <ul className="mt-1 flex flex-wrap gap-1.5">
            {message.citations.map((citation) => (
              <li key={`${message.id}-${citation.id}`}>
                <Link
                  href={citation.url}
                  className="inline-flex max-w-full items-center rounded-full border border-blue-200 bg-blue-50 px-2.5 py-0.5 text-xs font-medium text-blue-700 hover:bg-blue-100"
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
