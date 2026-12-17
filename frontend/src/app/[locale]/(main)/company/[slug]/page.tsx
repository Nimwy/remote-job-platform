import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { getLocale, getTranslations } from "next-intl/server";
import { Link } from "@/i18n/navigation";
import { JobCard } from "@/components/JobCard";
import { JsonLd } from "@/components/JsonLd";
import { serverGetCompany, serverListJobs } from "@/services/jobs";
import { breadcrumbJsonLd, collectionJsonLd } from "@/lib/structured-data";
import { alternates } from "@/lib/site";
import type { Locale } from "@/i18n/routing";

const PAGE_SIZE = 12;

type SearchParams = Record<string, string | string[] | undefined>;

function firstValue(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? value[0] : value;
}

function pageHref(slug: string, page: number): string {
  return page <= 1 ? `/company/${slug}` : `/company/${slug}?page=${page}`;
}

export async function generateMetadata({
  params,
}: {
  params: Promise<{ slug: string }>;
}): Promise<Metadata> {
  const { slug } = await params;
  const [company, t, locale] = await Promise.all([
    serverGetCompany(slug),
    getTranslations("company"),
    getLocale(),
  ]);
  return {
    title: company
      ? `${t("title", { name: company.name })} | Remote IT`
      : `${t("notFound")} | Remote IT`,
    description: company ? t("description", { name: company.name }) : t("notFoundFallback"),
    alternates: alternates(locale as Locale, `/company/${slug}`),
  };
}

export default async function CompanyPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<SearchParams>;
}) {
  const { slug } = await params;
  const query = await searchParams;
  const page = Math.max(1, Number(firstValue(query.page) ?? "1") || 1);

  const [company, jobsData, t, nav, locale] = await Promise.all([
    serverGetCompany(slug),
    serverListJobs({ company_slug: slug, page, page_size: PAGE_SIZE }),
    getTranslations("company"),
    getTranslations("nav"),
    getLocale(),
  ]);
  if (!company) {
    notFound();
  }

  const jobs = jobsData?.items ?? [];
  const total = jobsData?.total ?? company.job_count;
  const totalPages = jobsData?.total_pages ?? 0;
  const basePath = `/company/${slug}`;
  const loc = locale as Locale;

  return (
    <div className="mx-auto max-w-[1280px] px-6 py-8">
      <JsonLd
        data={collectionJsonLd({
          name: company.name,
          path: basePath,
          locale: loc,
          jobs,
        })}
      />
      <JsonLd
        data={breadcrumbJsonLd(
          [
            { name: nav("home"), path: "/" },
            { name: nav("findJobs"), path: "/jobs" },
            { name: company.name, path: basePath },
          ],
          loc,
        )}
      />
      <nav className="mb-4 flex flex-wrap items-center gap-1.5 text-body-sm text-secondary">
        <Link href="/" className="hover:text-primary">
          {nav("home")}
        </Link>
        <span>/</span>
        <Link href="/jobs" className="hover:text-primary">
          {nav("findJobs")}
        </Link>
        <span>/</span>
        <span className="text-on-surface">{company.name}</span>
      </nav>

      <h1 className="mb-2 font-display text-headline-lg">{t("title", { name: company.name })}</h1>
      <p className="mb-6 text-body-md text-secondary">{t("jobsCount", { count: total })}</p>

      {jobs.length > 0 ? (
        <>
          <div className="grid grid-cols-1 gap-6 md:grid-cols-2 lg:grid-cols-3">
            {jobs.map((job) => (
              <JobCard key={job.id} job={job} />
            ))}
          </div>
          {totalPages > 1 ? (
            <nav
              aria-label={t("paginationLabel")}
              className="mt-8 flex items-center justify-center gap-3"
            >
              {page > 1 ? (
                <Link
                  href={pageHref(slug, page - 1)}
                  className="rounded-lg border border-outline-variant bg-surface-container-lowest px-4 py-2 text-label-md text-on-surface transition-colors hover:bg-surface-container"
                >
                  {t("previous")}
                </Link>
              ) : (
                <span className="rounded-lg border border-outline-variant bg-surface-container-lowest px-4 py-2 text-label-md text-outline opacity-50">
                  {t("previous")}
                </span>
              )}
              <span className="text-body-sm text-secondary">
                {t("page", { page, total: totalPages })}
              </span>
              {page < totalPages ? (
                <Link
                  href={pageHref(slug, page + 1)}
                  className="rounded-lg border border-outline-variant bg-surface-container-lowest px-4 py-2 text-label-md text-on-surface transition-colors hover:bg-surface-container"
                >
                  {t("next")}
                </Link>
              ) : (
                <span className="rounded-lg border border-outline-variant bg-surface-container-lowest px-4 py-2 text-label-md text-outline opacity-50">
                  {t("next")}
                </span>
              )}
            </nav>
          ) : null}
        </>
      ) : (
        <p className="text-body-md text-secondary">{t("noJobs")}</p>
      )}
    </div>
  );
}
