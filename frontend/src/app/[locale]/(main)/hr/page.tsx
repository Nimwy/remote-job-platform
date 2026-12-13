import type { Metadata } from "next";
import { getLocale, getTranslations } from "next-intl/server";

import { HrJobsTable } from "@/components/HrJobsTable";
import { StatsCards } from "@/components/StatsCards";
import { ApiError, getHrJobs, getHrStats } from "@/lib/api";
import { Link } from "@/i18n/navigation";
import { cookieHeader, requireUser } from "@/lib/auth";
import { localeAlternates } from "@/lib/site";

export async function generateMetadata(): Promise<Metadata> {
  const [t, locale] = await Promise.all([getTranslations("hr"), getLocale()]);
  return { title: t("title"), alternates: localeAlternates(locale, "/hr"), robots: { index: false } };
}

const STATUS_TABS = ["", "draft", "pending", "approved", "rejected", "closed"];

export default async function HrDashboardPage({
  searchParams,
}: {
  searchParams: Promise<{ status?: string; page?: string }>;
}) {
  const user = await requireUser("/hr");
  const [t, statusT] = await Promise.all([
    getTranslations("hr"),
    getTranslations("status"),
  ]);
  const params = await searchParams;
  const status = params.status ?? "";
  const page = Math.max(1, Number(params.page ?? "1") || 1);

  if (user.role !== "hr") {
    return (
      <div className="rounded-xl border border-amber-200 bg-amber-50 p-6 text-sm text-amber-900">
        {t("notHr")}{" "}
        <Link href="/" className="font-medium underline">
          {t("home")}
        </Link>
      </div>
    );
  }

  if (user.status !== "active") {
    return (
      <div className="space-y-4">
        <h1 className="text-2xl font-semibold text-slate-900">{t("title")}</h1>
        <div className="rounded-xl border border-amber-200 bg-amber-50 p-6 text-sm text-amber-900">
          <p className="font-medium">{t("pendingTitle")}</p>
          <p className="mt-2">{t("pendingBody")}</p>
          <p className="mt-2 text-amber-800">
            {t("pendingStatus")} <strong>{statusT(user.status)}</strong>
          </p>
        </div>
      </div>
    );
  }

  const cookie = await cookieHeader();

  try {
    const [stats, jobs] = await Promise.all([
      getHrStats(cookie),
      getHrJobs(cookie, status, page),
    ]);

    return (
      <div className="space-y-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 className="text-2xl font-semibold text-slate-900">
              {t("greeting", { name: user.name })}
            </h1>
            <p className="mt-1 text-sm text-slate-600">
              {user.company_name ?? t("companyFallback")} · {user.email}
            </p>
          </div>
          <Link
            href="/hr/jobs/new"
            className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700"
          >
            {t("postJob")}
          </Link>
        </div>

        <StatsCards stats={stats} />

        <div className="flex flex-wrap gap-2">
          {STATUS_TABS.map((tab) => {
            const href = tab ? `/hr?status=${tab}` : "/hr";
            const active = status === tab;
            return (
              <Link
                key={tab || "all"}
                href={href}
                className={`rounded-full px-3 py-1 text-sm ${
                  active
                    ? "bg-slate-900 text-white"
                    : "border border-slate-300 bg-white text-slate-700 hover:border-slate-400"
                }`}
              >
                {tab ? statusT(tab) : t("all")}
              </Link>
            );
          })}
        </div>

        <HrJobsTable jobs={jobs.items} />

        {jobs.total_pages > 1 ? (
          <nav className="flex items-center justify-between text-sm">
            <div>
              {jobs.page > 1 ? (
                <Link
                  href={`/hr?${new URLSearchParams({ ...(status ? { status } : {}), page: String(jobs.page - 1) }).toString()}`}
                  className="rounded-lg border border-slate-300 bg-white px-3 py-2"
                >
                  {t("previous")}
                </Link>
              ) : null}
            </div>
            <span className="text-slate-600">
              {t("page", { page: jobs.page, total: jobs.total_pages })}
            </span>
            <div>
              {jobs.page < jobs.total_pages ? (
                <Link
                  href={`/hr?${new URLSearchParams({ ...(status ? { status } : {}), page: String(jobs.page + 1) }).toString()}`}
                  className="rounded-lg border border-slate-300 bg-white px-3 py-2"
                >
                  {t("next")}
                </Link>
              ) : null}
            </div>
          </nav>
        ) : null}
      </div>
    );
  } catch (caught) {
    const message = caught instanceof ApiError
      ? `${caught.message} (${caught.code})`
      : t("loadError");
    return (
      <div className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
        <p className="font-medium">{t("loadError")}</p>
        <p className="mt-1">{message}</p>
      </div>
    );
  }
}
