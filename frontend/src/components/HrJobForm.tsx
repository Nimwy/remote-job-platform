"use client";

import { useEffect, useState } from "react";
import { useTranslations } from "next-intl";

import { Link, useRouter } from "@/i18n/navigation";

import { ApiError, createHrJob, updateHrJob, type HrJobInput } from "@/lib/api";
import type { CatalogCategory, HrJob, Tag } from "@/types/api";

const JOB_TYPES = ["fulltime", "parttime", "freelance", "contract"] as const;

const CURRENCIES = ["VND", "USD", "EUR", "SGD", "JPY", "GBP"];

function toDatetimeLocal(value: string | null): string {
  if (!value) {
    return "";
  }
  const date = new Date(value);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function HrJobForm({
  mode,
  job,
  categories,
  tags,
}: {
  mode: "create" | "edit";
  job?: HrJob;
  categories: CatalogCategory[];
  tags: Tag[];
}) {
  const t = useTranslations("jobForm");
  const jobType = useTranslations("jobType");
  const router = useRouter();

  const [form, setForm] = useState({
    title: job?.title ?? "",
    category_id: String(job?.category.id ?? categories[0]?.id ?? ""),
    job_type: job?.job_type ?? "fulltime",
    description: job?.description ?? "",
    requirements: job?.requirements ?? "",
    location: job?.location ?? "",
    timezone: job?.timezone ?? "",
    salary_min: job?.salary_min != null ? String(job.salary_min) : "",
    salary_max: job?.salary_max != null ? String(job.salary_max) : "",
    currency: job?.currency ?? "",
    expires_at: toDatetimeLocal(job?.expires_at ?? null),
  });
  const [selectedTagIds, setSelectedTagIds] = useState<number[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const [dirty, setDirty] = useState(false);

  useEffect(() => {
    if (!dirty) {
      return;
    }
    const handler = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", handler);
    return () => window.removeEventListener("beforeunload", handler);
  }, [dirty]);

  function update<K extends keyof typeof form>(key: K, value: string) {
    setForm((current) => ({ ...current, [key]: value }));
    setDirty(true);
  }

  function toggleTag(id: number) {
    setDirty(true);
    setSelectedTagIds((current) =>
      current.includes(id) ? current.filter((value) => value !== id) : [...current, id],
    );
  }

  function buildPayload(): HrJobInput {
    return {
      title: form.title.trim(),
      category_id: Number(form.category_id),
      job_type: form.job_type,
      description: form.description,
      requirements: form.requirements,
      location: form.location.trim(),
      timezone: form.timezone.trim() || null,
      salary_min: form.salary_min === "" ? null : Number(form.salary_min),
      salary_max: form.salary_max === "" ? null : Number(form.salary_max),
      currency: form.currency || null,
      expires_at: form.expires_at ? new Date(form.expires_at).toISOString() : null,
      tag_ids: selectedTagIds,
    };
  }

  async function onSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPending(true);
    setError(null);
    try {
      const payload = buildPayload();
      const saved = mode === "create"
        ? await createHrJob(payload)
        : await updateHrJob(job!.id, payload);
      setDirty(false);
      router.replace(`/hr?updated=${saved.id}`);
      router.refresh();
    } catch (caught) {
      if (caught instanceof ApiError) {
        setError(
          caught.details.length > 0
            ? caught.details.map((detail) => `${detail.field}: ${detail.reason}`).join("; ")
            : caught.message,
        );
      } else {
        setError(t("saveFailed"));
      }
      setPending(false);
    }
  }

  return (
    <form onSubmit={onSubmit} className="space-y-5">
      <div className="grid gap-4 sm:grid-cols-2">
        <label className="flex flex-col gap-1 text-sm sm:col-span-2">
          <span className="text-slate-600">{t("title")}</span>
          <input
            required
            maxLength={200}
            id="title"
            name="title"
            value={form.title}
            onChange={(event) => update("title", event.target.value)}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("category")}</span>
          <select
            required
            id="category_id"
            name="category_id"
            value={form.category_id}
            onChange={(event) => update("category_id", event.target.value)}
            className="rounded-lg border border-slate-300 px-3 py-2"
          >
            {categories.map((category) => (
              <option key={category.id} value={category.id}>
                {category.name}
              </option>
            ))}
          </select>
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("jobType")}</span>
          <select
            id="job_type"
            name="job_type"
            value={form.job_type}
            onChange={(event) => update("job_type", event.target.value)}
            className="rounded-lg border border-slate-300 px-3 py-2"
          >
            {JOB_TYPES.map((type) => (
              <option key={type} value={type}>
                {jobType(type)}
              </option>
            ))}
          </select>
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("location")}</span>
          <input
            required
            maxLength={150}
            id="location"
            name="location"
            value={form.location}
            onChange={(event) => update("location", event.target.value)}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("timezone")}</span>
          <input
            maxLength={50}
            id="timezone"
            name="timezone"
            value={form.timezone}
            onChange={(event) => update("timezone", event.target.value)}
            placeholder="UTC+7"
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("salaryMin")}</span>
          <input
            type="number"
            min={0}
            step="0.01"
            id="salary_min"
            name="salary_min"
            value={form.salary_min}
            onChange={(event) => update("salary_min", event.target.value)}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("salaryMax")}</span>
          <input
            type="number"
            min={0}
            step="0.01"
            id="salary_max"
            name="salary_max"
            value={form.salary_max}
            onChange={(event) => update("salary_max", event.target.value)}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("currency")}</span>
          <select
            id="currency"
            name="currency"
            value={form.currency}
            onChange={(event) => update("currency", event.target.value)}
            className="rounded-lg border border-slate-300 px-3 py-2"
          >
            <option value="">{t("currencyNone")}</option>
            {CURRENCIES.map((currency) => (
              <option key={currency} value={currency}>
                {currency}
              </option>
            ))}
          </select>
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("expiresAt")}</span>
          <input
            type="datetime-local"
            id="expires_at"
            name="expires_at"
            value={form.expires_at}
            onChange={(event) => update("expires_at", event.target.value)}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>
      </div>

      <label className="flex flex-col gap-1 text-sm">
        <span className="text-slate-600">{t("description")}</span>
        <textarea
          required
          rows={6}
          id="description"
          name="description"
          value={form.description}
          onChange={(event) => update("description", event.target.value)}
          className="rounded-lg border border-slate-300 px-3 py-2"
        />
      </label>

      <label className="flex flex-col gap-1 text-sm">
        <span className="text-slate-600">{t("requirements")}</span>
        <textarea
          required
          rows={5}
          id="requirements"
          name="requirements"
          value={form.requirements}
          onChange={(event) => update("requirements", event.target.value)}
          className="rounded-lg border border-slate-300 px-3 py-2"
        />
      </label>

      <fieldset className="text-sm">
        <legend className="text-slate-600">{t("tags")}</legend>
        <div className="mt-2 flex flex-wrap gap-3">
          {tags.map((tag) => (
            <label key={tag.id} className="flex items-center gap-2 text-slate-700">
              <input
                type="checkbox"
                checked={selectedTagIds.includes(tag.id)}
                onChange={() => toggleTag(tag.id)}
              />
              {tag.name}
            </label>
          ))}
          {tags.length === 0 ? (
            <p className="text-slate-500">{t("noTags")}</p>
          ) : null}
        </div>
      </fieldset>

      {error ? (
        <p className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}

      <div className="flex items-center gap-3">
        <button
          type="submit"
          disabled={pending}
          className="rounded-lg bg-blue-600 px-5 py-2 font-medium text-white hover:bg-blue-700 disabled:opacity-60"
        >
          {pending ? t("saving") : mode === "create" ? t("createButton") : t("saveButton")}
        </button>
        <Link href="/hr" className="text-sm text-slate-600 hover:text-slate-900">
          {t("cancel")}
        </Link>
      </div>

      {mode === "edit" && job ? (
        <p className="text-xs text-slate-500">
          {t("reapprovalNote")}
        </p>
      ) : null}
    </form>
  );
}
