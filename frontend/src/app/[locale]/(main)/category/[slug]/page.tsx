import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { getLocale, getTranslations } from "next-intl/server";

import { JobCard } from "@/components/JobCard";
import { Pagination } from "@/components/Pagination";
import { CollectionPageJsonLd } from "@/components/seo/CollectionPageJsonLd";
import { Link } from "@/i18n/navigation";
import { ApiError, getCategories, searchJobs } from "@/lib/api";
import { localeAlternates } from "@/lib/site";
import type { JobListItem, PageResponse } from "@/types/api";

type Params = Promise<{ slug: string }>;

const PAGE_SIZE = 20;

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  const { slug } = await params;
  const [locale, t, categories] = await Promise.all([
    getLocale(),
    getTranslations("collection"),
    getCategories(),
  ]);
  const category = categories.find((item) => item.slug === slug);
  if (!category) {
    return { title: t("notFound") };
  }
  return {
    title: t("categoryTitle", { name: category.name }),
    description: t("categoryDescription", { name: category.name }),
    alternates: localeAlternates(locale, `/category/${slug}`),
  };
}

export default async function CategoryPage({
  params,
  searchParams,
}: {
  params: Params;
  searchParams: Promise<{ page?: string }>;
}) {
  const { slug } = await params;
  const page = Math.max(1, Number((await searchParams).page ?? "1") || 1);
  const [locale, t, categories] = await Promise.all([
    getLocale(),
    getTranslations("collection"),
    getCategories(),
  ]);
  const category = categories.find((item) => item.slug === slug);
  if (!category) {
    notFound();
  }

  let jobs: PageResponse<JobListItem> | null = null;
  let error: string | null = null;
  try {
    jobs = await searchJobs({ category: slug, page, page_size: PAGE_SIZE });
  } catch (caught) {
    error = caught instanceof ApiError ? caught.message : t("loadError");
  }

  return (
    <div className="space-y-6">
      <div>
        <Link href="/" className="text-sm text-blue-700 hover:underline">
          {t("back")}
        </Link>
        <h1 className="mt-2 text-2xl font-semibold text-slate-900">
          {t("categoryTitle", { name: category.name })}
        </h1>
        <p className="mt-1 text-sm text-slate-600">
          {t("categoryDescription", { name: category.name })}
        </p>
      </div>

      {error ? (
        <div className="rounded-xl border border-red-200 bg-red-50 p-4 text-sm text-red-700">
          <p className="font-medium">{t("loadError")}</p>
          <p className="mt-1">{error}</p>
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
          <p className="text-sm text-slate-600">{t("resultCount", { count: jobs.total })}</p>
          <div className="space-y-4">
            {jobs.items.map((job) => (
              <JobCard key={job.id} job={job} />
            ))}
          </div>
          <Pagination
            page={jobs.page}
            totalPages={jobs.total_pages}
            searchParams={{}}
            basePath={`/category/${slug}`}
          />
        </>
      ) : null}

      <CollectionPageJsonLd
        title={t("categoryTitle", { name: category.name })}
        description={t("categoryDescription", { name: category.name })}
        path={`/category/${slug}`}
        locale={locale}
        jobs={jobs?.items ?? []}
      />
    </div>
  );
}
