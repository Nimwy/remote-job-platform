"use client";

import { useEffect, useState } from "react";
import { useLocale, useTranslations } from "next-intl";

import { Link } from "@/i18n/navigation";
import {
  useAdminChatConversation,
  useAdminChatConversations,
  useAdminDeleteChatConversation,
} from "@/hooks/useAdminChatHistory";
import { getApiErrorMessage } from "@/lib/errors";
import type { AdminChatMessage } from "@/types";
import { Button } from "@/components/ui/Button";
import { Icon } from "@/components/ui/Icon";
import { Pagination } from "@/components/ui/Pagination";

const PAGE_SIZE = 20;
const PROVIDERS = ["ollama", "openai", "deepseek", "gemini", "custom", "stub"];
const PROMPT_PROFILES = ["LOCAL", "EXTERNAL"];
const MODES = ["RAG", "TOOL", "FOLLOW_UP", "DETAIL", "COMPARISON", "COUNT", "STATS"];

const selectClass =
  "h-10 w-full cursor-pointer rounded-lg border border-outline-variant bg-surface-container-lowest px-3 text-sm focus:border-primary focus:outline-none";
const inputClass =
  "h-10 w-full rounded-lg border border-outline-variant bg-surface-container-lowest px-3 text-sm focus:border-primary focus:outline-none";
const textInputClass =
  "h-10 w-full rounded-lg border border-outline-variant bg-surface-container-lowest pl-10 pr-3 text-sm focus:border-primary focus:outline-none";

function startOfDayIso(date: string): string | undefined {
  if (!date) {
    return undefined;
  }
  const parsed = new Date(`${date}T00:00:00`);
  return Number.isNaN(parsed.getTime()) ? undefined : parsed.toISOString();
}

function endOfDayIso(date: string): string | undefined {
  if (!date) {
    return undefined;
  }
  const parsed = new Date(`${date}T23:59:59.999`);
  return Number.isNaN(parsed.getTime()) ? undefined : parsed.toISOString();
}

function prettyJson(value: unknown): string {
  if (value === null || value === undefined) {
    return "";
  }
  try {
    return JSON.stringify(value, null, 2);
  } catch {
    return String(value);
  }
}

function CopyButton({ text }: { text: string }) {
  const t = useTranslations("chatHistory");
  const [copied, setCopied] = useState(false);

  async function handleCopy() {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      // Clipboard có thể bị chặn; bỏ qua
    }
  }

  return (
    <button
      type="button"
      onClick={() => void handleCopy()}
      className="rounded-md border border-outline-variant bg-surface px-2 py-1 text-label-sm text-primary hover:bg-surface-container"
    >
      {copied ? t("copied") : t("copy")}
    </button>
  );
}

function MetaBadge({
  children,
  tone = "neutral",
}: {
  children: React.ReactNode;
  tone?: "neutral" | "primary" | "error";
}) {
  const classes =
    tone === "error"
      ? "bg-error-container text-on-error-container"
      : tone === "primary"
        ? "bg-primary-fixed/50 text-primary"
        : "bg-surface-container-high text-on-surface-variant";
  return (
    <span className={`inline-flex items-center rounded-full px-2.5 py-0.5 text-label-sm ${classes}`}>
      {children}
    </span>
  );
}

export function AdminChatHistory() {
  const t = useTranslations("chatHistory");
  const e = useTranslations("errors");
  const locale = useLocale();

  const [searchInput, setSearchInput] = useState("");
  const [modelInput, setModelInput] = useState("");
  const [q, setQ] = useState("");
  const [model, setModel] = useState("");
  const [provider, setProvider] = useState("");
  const [promptProfile, setPromptProfile] = useState("");
  const [mode, setMode] = useState("");
  const [degraded, setDegraded] = useState("");
  const [hasTools, setHasTools] = useState("");
  const [fromDate, setFromDate] = useState("");
  const [toDate, setToDate] = useState("");
  const [page, setPage] = useState(1);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setQ(searchInput.trim());
      setPage(1);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [searchInput]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setModel(modelInput.trim());
      setPage(1);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [modelInput]);

  const listeners = useAdminChatConversations({
    q: q || undefined,
    provider: provider || undefined,
    model: model || undefined,
    prompt_profile: promptProfile || undefined,
    mode: mode || undefined,
    degraded: degraded === "" ? undefined : degraded === "true",
    has_tools: hasTools === "" ? undefined : hasTools === "true",
    from: startOfDayIso(fromDate),
    to: endOfDayIso(toDate),
    page,
    page_size: PAGE_SIZE,
  });
  const detailQuery = useAdminChatConversation(selectedId);
  const deleteMutation = useAdminDeleteChatConversation();

  function formatDate(value: string | null | undefined): string {
    if (!value) {
      return t("notAvailable");
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
      return value;
    }
    return date.toLocaleString(locale === "vi" ? "vi-VN" : "en-US");
  }

  function resetFilters() {
    setSearchInput("");
    setModelInput("");
    setProvider("");
    setPromptProfile("");
    setMode("");
    setDegraded("");
    setHasTools("");
    setFromDate("");
    setToDate("");
    setPage(1);
  }

  function updateFilter(setter: (value: string) => void, value: string) {
    setter(value);
    setPage(1);
  }

  function handleDelete(id: string) {
    if (!window.confirm(t("deleteConfirm"))) {
      return;
    }
    setDeleteError(null);
    deleteMutation.mutate(id, {
      onSuccess: () => setSelectedId(null),
      onError: (caught) => setDeleteError(getApiErrorMessage(e, caught)),
    });
  }

  if (selectedId) {
    const detail = detailQuery.data;
    return (
      <div className="mx-auto max-w-[960px]">
        <div className="mb-6 flex flex-wrap items-center gap-3">
          <Button type="button" variant="outline" onClick={() => setSelectedId(null)}>
            <Icon name="arrow_back" className="text-[18px]" />
            {t("back")}
          </Button>
          <h1 className="font-display text-headline-lg text-on-surface">{t("detailTitle")}</h1>
          <Button
            type="button"
            variant="danger"
            className="ml-auto"
            onClick={() => handleDelete(selectedId)}
            disabled={deleteMutation.isPending}
          >
            <Icon name="delete" className="text-[18px]" />
            {deleteMutation.isPending ? t("deleting") : t("delete")}
          </Button>
        </div>

        {deleteError ? (
          <div
            role="alert"
            className="mb-4 rounded-xl border border-error/30 bg-error-container px-4 py-3 text-body-sm text-on-error-container"
          >
            {deleteError}
          </div>
        ) : null}

        {detailQuery.isLoading ? (
          <p className="text-body-md text-secondary">{t("loading")}</p>
        ) : detailQuery.isError || !detail ? (
          <div
            role="alert"
            className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-error/30 bg-error-container px-4 py-3 text-body-sm text-on-error-container"
          >
            <span>{t("detailLoadError")}</span>
            <Button type="button" variant="outline" onClick={() => void detailQuery.refetch()}>
              {t("retry")}
            </Button>
          </div>
        ) : (
          <>
            <section className="mb-6 rounded-xl border border-outline-variant bg-surface-container-lowest p-5 shadow-sm">
              <dl className="grid grid-cols-1 gap-x-6 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
                <div className="min-w-0">
                  <dt className="text-label-sm text-secondary">ID</dt>
                  <dd className="break-all font-mono text-body-sm text-on-surface">{detail.id}</dd>
                </div>
                <div>
                  <dt className="text-label-sm text-secondary">{t("createdAt")}</dt>
                  <dd className="text-body-sm text-on-surface">{formatDate(detail.created_at)}</dd>
                </div>
                <div>
                  <dt className="text-label-sm text-secondary">{t("updatedAt")}</dt>
                  <dd className="text-body-sm text-on-surface">{formatDate(detail.updated_at)}</dd>
                </div>
                <div>
                  <dt className="text-label-sm text-secondary">{t("provider")}</dt>
                  <dd className="text-body-sm text-on-surface">{detail.provider ?? t("notAvailable")}</dd>
                </div>
                <div>
                  <dt className="text-label-sm text-secondary">{t("model")}</dt>
                  <dd className="break-all text-body-sm text-on-surface">{detail.model ?? t("notAvailable")}</dd>
                </div>
                <div>
                  <dt className="text-label-sm text-secondary">{t("promptProfile")}</dt>
                  <dd className="text-body-sm text-on-surface">{detail.prompt_profile ?? t("notAvailable")}</dd>
                </div>
                <div>
                  <dt className="text-label-sm text-secondary">{t("messageCount")}</dt>
                  <dd className="text-body-sm text-on-surface">{detail.message_count}</dd>
                </div>
                <div>
                  <dt className="text-label-sm text-secondary">{t("lastMode")}</dt>
                  <dd className="text-body-sm text-on-surface">{detail.last_mode ?? t("notAvailable")}</dd>
                </div>
                <div>
                  <dt className="text-label-sm text-secondary">{t("locale")}</dt>
                  <dd className="text-body-sm text-on-surface">{detail.locale ?? t("notAvailable")}</dd>
                </div>
                <div className="sm:col-span-2 lg:col-span-3">
                  <dt className="mb-1 text-label-sm text-secondary">{t("flags")}</dt>
                  <dd className="flex flex-wrap gap-1.5">
                    {detail.has_tools ? <MetaBadge tone="primary">{t("toolBadge")}</MetaBadge> : null}
                    {detail.has_degraded ? <MetaBadge tone="error">{t("degradedBadge")}</MetaBadge> : null}
                    {detail.closed_at ? <MetaBadge>{t("closedBadge")}</MetaBadge> : null}
                  </dd>
                </div>
              </dl>
            </section>

            <section className="space-y-4">
              {detail.messages.map((message) => (
                <MessageCard key={message.id} message={message} formatDate={formatDate} />
              ))}
            </section>
          </>
        )}
      </div>
    );
  }

  const items = listeners.data?.items ?? [];
  const totalPages = listeners.data?.total_pages ?? 0;

  return (
    <div>
      <header className="mb-6">
        <h1 className="font-display text-headline-lg text-on-surface">{t("title")}</h1>
        <p className="mt-1 text-body-md text-on-surface-variant">{t("subtitle")}</p>
      </header>

      <div className="mb-4 grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-4">
        <div className="relative">
          <Icon name="search" className="absolute left-3 top-1/2 -translate-y-1/2 text-outline" />
          <input
            value={searchInput}
            onChange={(event) => setSearchInput(event.target.value)}
            placeholder={t("searchPlaceholder")}
            aria-label={t("searchPlaceholder")}
            className={textInputClass}
          />
        </div>
        <input
          value={modelInput}
          onChange={(event) => setModelInput(event.target.value)}
          placeholder={t("modelPlaceholder")}
          aria-label={t("model")}
          className={inputClass}
        />
        <select
          value={provider}
          onChange={(event) => updateFilter(setProvider, event.target.value)}
          aria-label={t("provider")}
          className={selectClass}
        >
          <option value="">{t("allProviders")}</option>
          {PROVIDERS.map((item) => (
            <option key={item} value={item}>
              {item}
            </option>
          ))}
        </select>
        <select
          value={promptProfile}
          onChange={(event) => updateFilter(setPromptProfile, event.target.value)}
          aria-label={t("promptProfile")}
          className={selectClass}
        >
          <option value="">{t("allProfiles")}</option>
          {PROMPT_PROFILES.map((item) => (
            <option key={item} value={item}>
              {item}
            </option>
          ))}
        </select>
        <select
          value={mode}
          onChange={(event) => updateFilter(setMode, event.target.value)}
          aria-label={t("mode")}
          className={selectClass}
        >
          <option value="">{t("allModes")}</option>
          {MODES.map((item) => (
            <option key={item} value={item}>
              {item}
            </option>
          ))}
        </select>
        <select
          value={degraded}
          onChange={(event) => updateFilter(setDegraded, event.target.value)}
          aria-label={t("degraded")}
          className={selectClass}
        >
          <option value="">{`${t("degraded")}: ${t("allValues")}`}</option>
          <option value="true">{t("trueOption")}</option>
          <option value="false">{t("falseOption")}</option>
        </select>
        <select
          value={hasTools}
          onChange={(event) => updateFilter(setHasTools, event.target.value)}
          aria-label={t("hasTools")}
          className={selectClass}
        >
          <option value="">{`${t("hasTools")}: ${t("allValues")}`}</option>
          <option value="true">{t("trueOption")}</option>
          <option value="false">{t("falseOption")}</option>
        </select>
        <div className="grid grid-cols-2 gap-2">
          <input
            type="date"
            value={fromDate}
            onChange={(event) => updateFilter(setFromDate, event.target.value)}
            aria-label={t("from")}
            className={inputClass}
          />
          <input
            type="date"
            value={toDate}
            onChange={(event) => updateFilter(setToDate, event.target.value)}
            aria-label={t("to")}
            className={inputClass}
          />
        </div>
        <div>
          <Button type="button" variant="ghost" onClick={resetFilters}>
            <Icon name="filter_alt_off" className="text-[18px]" />
            {t("resetFilters")}
          </Button>
        </div>
      </div>

      {listeners.isLoading ? (
        <p className="text-body-md text-secondary">{t("loading")}</p>
      ) : listeners.isError ? (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-error/30 bg-error-container px-4 py-3 text-body-sm text-on-error-container"
        >
          <span>{t("loadError")}</span>
          <Button type="button" variant="outline" onClick={() => void listeners.refetch()}>
            {t("retry")}
          </Button>
        </div>
      ) : items.length === 0 ? (
        <p className="text-body-md text-secondary">{t("empty")}</p>
      ) : (
        <div className="overflow-x-auto rounded-xl border border-outline-variant bg-surface-container-lowest">
          <table className="w-full text-left">
            <thead className="border-b border-outline-variant bg-surface text-label-sm text-secondary">
              <tr>
                <th className="p-4 font-semibold">{t("updatedAt")}</th>
                <th className="p-4 font-semibold">{t("conversation")}</th>
                <th className="p-4 text-right font-semibold">{t("messages")}</th>
                <th className="p-4 font-semibold">{t("model")}</th>
                <th className="p-4 font-semibold">{t("mode")}</th>
                <th className="p-4 font-semibold">{t("flags")}</th>
                <th className="p-4 text-right font-semibold">{t("actions")}</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-outline-variant text-body-sm">
              {items.map((conversation) => (
                <tr key={conversation.id} className="align-top hover:bg-surface-container-low">
                  <td className="whitespace-nowrap p-4 text-secondary">
                    {formatDate(conversation.updated_at)}
                  </td>
                  <td className="max-w-[360px] p-4">
                    <div className="line-clamp-2 font-medium text-on-surface">
                      {conversation.first_message ?? t("notAvailable")}
                    </div>
                    {conversation.last_message ? (
                      <div className="mt-1 line-clamp-2 text-[12px] text-secondary">
                        {conversation.last_message}
                      </div>
                    ) : null}
                  </td>
                  <td className="p-4 text-right">{conversation.message_count}</td>
                  <td className="p-4 text-secondary">
                    <div>{conversation.provider ?? t("notAvailable")}</div>
                    {conversation.model ? <div className="text-[12px]">{conversation.model}</div> : null}
                    {conversation.prompt_profile ? (
                      <div className="text-[12px]">{conversation.prompt_profile}</div>
                    ) : null}
                  </td>
                  <td className="p-4">
                    {conversation.last_mode ? (
                      <MetaBadge>{conversation.last_mode}</MetaBadge>
                    ) : (
                      t("notAvailable")
                    )}
                  </td>
                  <td className="p-4">
                    <div className="flex flex-wrap gap-1.5">
                      {conversation.has_tools ? (
                        <MetaBadge tone="primary">{t("toolBadge")}</MetaBadge>
                      ) : null}
                      {conversation.has_degraded ? (
                        <MetaBadge tone="error">{t("degradedBadge")}</MetaBadge>
                      ) : null}
                      {conversation.closed_at ? <MetaBadge>{t("closedBadge")}</MetaBadge> : null}
                    </div>
                  </td>
                  <td className="p-4 text-right">
                    <Button
                      type="button"
                      variant="outline"
                      onClick={() => {
                        setDeleteError(null);
                        setSelectedId(conversation.id);
                      }}
                    >
                      {t("detail")}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <Pagination page={page} totalPages={totalPages} onPageChange={setPage} />
    </div>
  );
}

function MessageCard({
  message,
  formatDate,
}: {
  message: AdminChatMessage;
  formatDate: (value: string | null | undefined) => string;
}) {
  const t = useTranslations("chatHistory");
  const isUser = message.role === "user";
  const citations = message.citations ?? [];

  return (
    <article className="rounded-xl border border-outline-variant bg-surface-container-lowest p-4 shadow-sm">
      <div className="mb-2 flex flex-wrap items-center gap-2">
        <span className="font-display text-label-md text-on-surface">
          {isUser ? t("user") : t("assistant")}
        </span>
        <span className="text-label-sm text-secondary">{formatDate(message.created_at)}</span>
        {!isUser && message.mode ? <MetaBadge>{message.mode}</MetaBadge> : null}
        {!isUser && message.provider ? (
          <span className="text-label-sm text-secondary">
            {message.provider}
            {message.model ? ` · ${message.model}` : ""}
            {message.prompt_profile ? ` · ${message.prompt_profile}` : ""}
          </span>
        ) : null}
        {!isUser && message.degraded ? <MetaBadge tone="error">{t("degradedBadge")}</MetaBadge> : null}
        {!isUser && message.latency_ms != null ? (
          <span className="text-label-sm text-secondary">{message.latency_ms} ms</span>
        ) : null}
      </div>

      <div className="whitespace-pre-wrap break-words text-body-sm text-on-surface">
        {message.content}
      </div>

      {citations.length > 0 ? (
        <div className="mt-3">
          <p className="text-label-sm uppercase tracking-wide text-secondary">{t("citations")}</p>
          <ul className="mt-1 flex flex-wrap gap-1.5">
            {citations.map((citation) => (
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

      {!isUser && (message.system_prompt || message.tool_trace != null || message.request_meta != null) ? (
        <div className="mt-3 space-y-2">
          {message.system_prompt ? (
            <details className="rounded-lg border border-outline-variant bg-surface p-3">
              <summary className="cursor-pointer text-label-sm font-medium text-on-surface">
                {t("systemPrompt")}
              </summary>
              <div className="mt-2 flex justify-end">
                <CopyButton text={message.system_prompt} />
              </div>
              <pre className="mt-2 max-h-96 overflow-auto whitespace-pre-wrap break-words rounded-lg bg-surface-container-lowest p-3 text-[12px] text-on-surface">
                {message.system_prompt}
              </pre>
            </details>
          ) : null}
          {message.tool_trace != null ? (
            <details className="rounded-lg border border-outline-variant bg-surface p-3">
              <summary className="cursor-pointer text-label-sm font-medium text-on-surface">
                {t("toolTrace")}
              </summary>
              <pre className="mt-2 max-h-80 overflow-auto whitespace-pre-wrap break-words rounded-lg bg-surface-container-lowest p-3 text-[12px] text-on-surface">
                {prettyJson(message.tool_trace)}
              </pre>
            </details>
          ) : null}
          {message.request_meta != null ? (
            <details className="rounded-lg border border-outline-variant bg-surface p-3">
              <summary className="cursor-pointer text-label-sm font-medium text-on-surface">
                {t("requestMeta")}
              </summary>
              <pre className="mt-2 max-h-60 overflow-auto whitespace-pre-wrap break-words rounded-lg bg-surface-container-lowest p-3 text-[12px] text-on-surface">
                {prettyJson(message.request_meta)}
              </pre>
            </details>
          ) : null}
        </div>
      ) : null}
    </article>
  );
}
