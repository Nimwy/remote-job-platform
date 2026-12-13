import { getTranslations } from "next-intl/server";

import { Link } from "@/i18n/navigation";
import type { CatalogCategory, Tag } from "@/types/api";

type FilterValues = {
  q?: string;
  category?: string;
  tags?: string;
  job_type?: string;
  salary_min?: string;
  salary_max?: string;
  location?: string;
  timezone?: string;
};

const JOB_TYPES = ["", "fulltime", "parttime", "freelance", "contract"] as const;

export async function FilterBar({
  categories,
  tags,
  values,
}: {
  categories: CatalogCategory[];
  tags: Tag[];
  values: FilterValues;
}) {
  const [t, jobType] = await Promise.all([
    getTranslations("filters"),
    getTranslations("jobType"),
  ]);

  return (
    <form method="get" className="rounded-xl border border-slate-200 bg-white p-4">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("keyword")}</span>
          <input
            type="search"
            name="q"
            defaultValue={values.q ?? ""}
            placeholder={t("keywordPlaceholder")}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("category")}</span>
          <select
            name="category"
            defaultValue={values.category ?? ""}
            className="rounded-lg border border-slate-300 px-3 py-2"
          >
            <option value="">{t("allCategories")}</option>
            {categories.map((category) => (
              <option key={category.id} value={category.slug}>
                {category.name}
              </option>
            ))}
          </select>
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("jobType")}</span>
          <select
            name="job_type"
            defaultValue={values.job_type ?? ""}
            className="rounded-lg border border-slate-300 px-3 py-2"
          >
            {JOB_TYPES.map((type) => (
              <option key={type} value={type}>
                {type === "" ? jobType("all") : jobType(type)}
              </option>
            ))}
          </select>
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("location")}</span>
          <input
            type="text"
            name="location"
            defaultValue={values.location ?? ""}
            placeholder={t("locationPlaceholder")}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("salaryMin")}</span>
          <input
            type="number"
            name="salary_min"
            min={0}
            defaultValue={values.salary_min ?? ""}
            placeholder="1000"
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("salaryMax")}</span>
          <input
            type="number"
            name="salary_max"
            min={0}
            defaultValue={values.salary_max ?? ""}
            placeholder="3000"
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("timezone")}</span>
          <input
            type="text"
            name="timezone"
            defaultValue={values.timezone ?? ""}
            placeholder={t("timezonePlaceholder")}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("tags")}</span>
          <input
            type="text"
            name="tags"
            defaultValue={values.tags ?? ""}
            placeholder={tags.slice(0, 3).map((tag) => tag.slug).join(",") || t("tagsPlaceholder")}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>
      </div>

      <div className="mt-4 flex items-center gap-3">
        <button
          type="submit"
          className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700"
        >
          {t("search")}
        </button>
        <Link href="/" className="text-sm text-slate-600 hover:text-slate-900">
          {t("clear")}
        </Link>
      </div>
    </form>
  );
}
