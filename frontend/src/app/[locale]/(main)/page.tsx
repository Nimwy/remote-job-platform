import type { Metadata } from "next";
import { getLocale, getTranslations } from "next-intl/server";

import { FilterBar } from "@/components/FilterBar";
import { JobListJsonLd } from "@/components/seo/JobListJsonLd";
import { JobCard } from "@/components/JobCard";
import { Pagination } from "@/components/Pagination";
import { ApiError, getCategories, getTags, searchJobs } from "@/lib/api";
import { localeAlternates } from "@/lib/site";
import type { CatalogCategory, JobListItem, PageResponse, Tag } from "@/types/api";

const PAGE_SIZE = 20;

type SearchParams = Record<string, string | string[] | undefined>;

function firstValue(value: string | string[] | undefined): string | undefined {
  if (Array.isArray(value)) {
    return value[0];
  }
  return value;
}

export async function generateMetadata(): Promise<Metadata> {
  const [t, locale] = await Promise.all([getTranslations("home"), getLocale()]);
  return {
    title: t("title"),
    description: t("subtitle"),
    alternates: localeAlternates(locale, "/"),
  };
}

export default async function HomePage({
  searchParams,
  basePath = "/",
}: {
  searchParams: Promise<SearchParams>;
  basePath?: string;
}) {
  const params = await searchParams;
  const page = Math.max(1, Number(firstValue(params.page) ?? "1") || 1);
  const [t, locale] = await Promise.all([getTranslations("home"), getLocale()]);

  const filters = {
    q: firstValue(params.q),
    category: firstValue(params.category),
    tags: firstValue(params.tags),
    job_type: firstValue(params.job_type),
    salary_min: firstValue(params.salary_min),
    salary_max: firstValue(params.salary_max),
    location: firstValue(params.location),
    timezone: firstValue(params.timezone),
  };

  let jobs: PageResponse<JobListItem> | null = null;
  let categories: CatalogCategory[] = [];
  let tags: Tag[] = [];
  let error: { code: string; message: string } | null = null;

  try {
    const [jobPage, categoryList, tagList] = await Promise.all([
      searchJobs({ ...filters, page, page_size: PAGE_SIZE }),
      getCategories(),
      getTags(),
    ]);
    jobs = jobPage;
    categories = categoryList;
    tags = tagList;
  } catch (caught) {
    if (caught instanceof ApiError) {
      error = { code: caught.code, message: caught.message };
    } else {
      error = { code: "unknown", message: "Đã xảy ra lỗi không xác định" };
    }
  }

  return (
    <div className="space-y-6">
      <section>
        <h1 className="text-2xl font-semibold text-slate-900">{t("title")}</h1>
        <p className="mt-1 text-slate-600">{t("subtitle")}</p>
      </section>

      <FilterBar categories={categories} tags={tags} values={filters} />

      {error ? (
        <div className="rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          <p className="font-medium">{t("loadError")}</p>
          <p className="mt-1">
            {error.message} <span className="text-red-500">({error.code})</span>
          </p>
          <p className="mt-2 text-red-600">{t("loadErrorHint")}</p>
        </div>
      ) : null}

      {!error && jobs && jobs.items.length === 0 ? (
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center">
          <p className="font-medium text-slate-800">{t("empty")}</p>
          <p className="mt-1 text-sm text-slate-600">{t("emptyHint")}</p>
        </div>
      ) : null}

      {!error && jobs && jobs.items.length > 0 ? (
        <>
          <p className="text-sm text-slate-600">
            {t("resultCount", { count: jobs.total })}
          </p>
          <div className="space-y-4">
            {jobs.items.map((job) => (
              <JobCard key={job.id} job={job} />
            ))}
          </div>
          <Pagination
            page={jobs.page}
            totalPages={jobs.total_pages}
            searchParams={params}
            basePath={basePath}
          />
          <JobListJsonLd jobs={jobs.items} locale={locale} />
        </>
      ) : null}
    </div>
  );
}
