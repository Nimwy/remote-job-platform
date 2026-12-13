import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { getLocale, getTranslations } from "next-intl/server";

import { JobPostingJsonLd } from "@/components/seo/JobPostingJsonLd";
import { JobBreadcrumbJsonLd } from "@/components/seo/JobListJsonLd";
import { RichText } from "@/components/RichText";
import { Link } from "@/i18n/navigation";
import { contactHref, formatDate, formatSalary } from "@/lib/format";
import { ApiError, getJob } from "@/lib/api";
import { jobCanonicalPath, parseJobId } from "@/lib/jobUrl";
import { SITE_NAME, absoluteUrl, localeAlternates } from "@/lib/site";
import type { JobDetail } from "@/types/api";

type Params = Promise<{ slugId: string }>;

const CONTACT_KEYS: Record<string, string> = {
  email: "contactEmail",
  phone: "contactPhone",
  zalo: "contactZalo",
  telegram: "contactTelegram",
  linkedin: "contactLinkedin",
};

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  const { slugId } = await params;
  const [t, locale] = await Promise.all([getTranslations("jobDetail"), getLocale()]);
  const id = parseJobId(slugId);
  if (id === null) {
    return { title: t("notFoundTitle") };
  }

  try {
    const job = await getJob(id);
    const canonical = jobCanonicalPath(job);
    const description = job.description.replace(/\s+/g, " ").slice(0, 160);

    return {
      title: `${job.title} — ${job.company_name}`,
      description,
      alternates: localeAlternates(locale, canonical),
      openGraph: {
        type: "website",
        url: absoluteUrl(canonical, locale),
        title: `${job.title} — ${job.company_name}`,
        description,
        siteName: SITE_NAME,
      },
      twitter: {
        card: "summary",
        title: `${job.title} — ${job.company_name}`,
        description,
      },
    };
  } catch {
    return { title: t("notFoundTitle") };
  }
}

export default async function JobDetailPage({ params }: { params: Params }) {
  const { slugId } = await params;
  const id = parseJobId(slugId);
  if (id === null) {
    notFound();
  }

  const [t, jobType, locale] = await Promise.all([
    getTranslations("jobDetail"),
    getTranslations("jobType"),
    getLocale(),
  ]);

  let job: JobDetail | null = null;
  let error: { code: string; message: string } | null = null;

  try {
    job = await getJob(id);
  } catch (caught) {
    if (caught instanceof ApiError) {
      error = { code: caught.code, message: caught.message };
    } else {
      error = { code: "unknown", message: "An unknown error occurred" };
    }
  }

  if (error || !job) {
    return (
      <div className="space-y-4">
        <Link href="/" className="text-sm text-blue-700 hover:underline">
          {t("back")}
        </Link>
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center">
          <p className="text-lg font-medium text-slate-900">{t("notFoundTitle")}</p>
          <p className="mt-2 text-sm text-slate-600">
            {error?.message ?? t("notFoundFallback")}
          </p>
        </div>
      </div>
    );
  }

  const canonical = jobCanonicalPath(job);
  const isLegacyUrl = slugId !== `${job.slug}-${job.id}`;

  return (
    <article className="space-y-6">
      {isLegacyUrl ? (
        <p className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">
          {t("legacyUrl")}{" "}
          <Link href={canonical} className="font-medium underline">
            {canonical}
          </Link>
          .
        </p>
      ) : null}

      <Link href="/" className="text-sm text-blue-700 hover:underline">
        {t("back")}
      </Link>

      <header className="rounded-xl border border-slate-200 bg-white p-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold text-slate-900">{job.title}</h1>
            <p className="mt-1 text-slate-600">{job.company_name}</p>
          </div>
          <span className="rounded-full bg-blue-50 px-3 py-1 text-sm font-medium text-blue-700">
            {jobType(job.job_type)}
          </span>
        </div>

        <dl className="mt-5 grid gap-3 text-sm sm:grid-cols-2">
          <div>
            <dt className="text-slate-500">{t("category")}</dt>
            <dd className="font-medium text-slate-800">
              <Link
                href={`/category/${job.category.slug}`}
                className="hover:text-blue-700 hover:underline"
              >
                {job.category.name}
              </Link>
            </dd>
          </div>
          <div>
            <dt className="text-slate-500">{t("salary")}</dt>
            <dd className="font-medium text-slate-800">
              {formatSalary(job.salary_min, job.salary_max, job.currency)}
            </dd>
          </div>
          <div>
            <dt className="text-slate-500">{t("location")}</dt>
            <dd className="font-medium text-slate-800">{job.location ?? t("unknown")}</dd>
          </div>
          <div>
            <dt className="text-slate-500">{t("timezone")}</dt>
            <dd className="font-medium text-slate-800">{job.timezone ?? t("unknown")}</dd>
          </div>
          <div>
            <dt className="text-slate-500">{t("postedAt")}</dt>
            <dd className="font-medium text-slate-800">{formatDate(job.created_at)}</dd>
          </div>
          <div>
            <dt className="text-slate-500">{t("expiresAt")}</dt>
            <dd className="font-medium text-slate-800">
              {job.expires_at ? formatDate(job.expires_at) : t("noExpiry")}
            </dd>
          </div>
        </dl>

        {job.tags.length > 0 ? (
          <ul className="mt-4 flex flex-wrap gap-2">
            {job.tags.map((tag, index) => (
              <li key={tag}>
                <Link
                  href={`/tag/${job.tag_slugs[index] ?? tag}`}
                  className="rounded bg-slate-100 px-2 py-1 text-xs text-slate-700 hover:bg-slate-200"
                >
                  {tag}
                </Link>
              </li>
            ))}
          </ul>
        ) : null}
      </header>

      <section className="rounded-xl border border-slate-200 bg-white p-6">
        <h2 className="text-lg font-semibold text-slate-900">{t("description")}</h2>
        <div className="mt-3">
          <RichText text={job.description} />
        </div>

        <h2 className="mt-6 text-lg font-semibold text-slate-900">{t("requirements")}</h2>
        <div className="mt-3">
          <RichText text={job.requirements} />
        </div>
      </section>

      <section className="rounded-xl border border-slate-200 bg-white p-6">
        <h2 className="text-lg font-semibold text-slate-900">{t("contact")}</h2>
        {job.contacts.length === 0 ? (
          <p className="mt-2 text-sm text-slate-600">{t("noContact")}</p>
        ) : (
          <ul className="mt-3 space-y-2 text-sm">
            {job.contacts.map((contact) => {
              const href = contactHref(contact.channel, contact.value);
              return (
                <li key={`${contact.channel}-${contact.value}`}>
                  <span className="text-slate-500">
                    {t(CONTACT_KEYS[contact.channel] ?? "contact")}:{" "}
                  </span>
                  {href ? (
                    <a href={href} className="font-medium text-blue-700 hover:underline">
                      {contact.value}
                    </a>
                  ) : (
                    <span className="font-medium text-slate-800">{contact.value}</span>
                  )}
                </li>
              );
            })}
          </ul>
        )}
        <p className="mt-4 text-xs text-slate-400">{t("viewsNote", { views: job.views })}</p>
      </section>

      <JobPostingJsonLd job={job} locale={locale} />
      <JobBreadcrumbJsonLd job={job} locale={locale} />
    </article>
  );
}
