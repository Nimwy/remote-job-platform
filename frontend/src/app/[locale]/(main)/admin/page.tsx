import type { Metadata } from "next";
import { getTranslations } from "next-intl/server";

import { Link } from "@/i18n/navigation";
import { getAdminJobs, getAdminUsers } from "@/lib/api";
import { cookieHeader, requireAdmin } from "@/lib/auth";

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations("admin");
  return { title: t("title"), robots: { index: false } };
}

export default async function AdminDashboardPage() {
  await requireAdmin("/admin");
  const t = await getTranslations("admin");
  const cookie = await cookieHeader();

  let pendingHr = 0;
  let pendingJobs = 0;
  let error: string | null = null;

  try {
    const [hrPage, jobPage] = await Promise.all([
      getAdminUsers(cookie, { status: "pending", page: 1, page_size: 1 }),
      getAdminJobs(cookie, { status: "pending", page: 1, page_size: 1 }),
    ]);
    pendingHr = hrPage.total;
    pendingJobs = jobPage.total;
  } catch (caught) {
    error = caught instanceof Error ? caught.message : t("loadError");
  }

  const cards = [
    {
      href: "/admin/hr",
      title: t("hrTitle"),
      value: t("pendingCount", { count: pendingHr }),
      description: t("hrDesc"),
    },
    {
      href: "/admin/jobs",
      title: t("jobsTitle"),
      value: t("pendingCount", { count: pendingJobs }),
      description: t("jobsDesc"),
    },
    {
      href: "/admin/catalog",
      title: t("catalogTitle"),
      value: t("catalogValue"),
      description: t("catalogDesc"),
    },
  ];

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-semibold text-slate-900">{t("title")}</h1>
        <p className="mt-1 text-sm text-slate-600">{t("subtitle")}</p>
      </div>

      {error ? (
        <p className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}

      <div className="grid gap-4 sm:grid-cols-3">
        {cards.map((card) => (
          <Link
            key={card.href}
            href={card.href}
            className="rounded-xl border border-slate-200 bg-white p-5 transition hover:border-slate-300"
          >
            <p className="text-sm text-slate-500">{card.title}</p>
            <p className="mt-2 text-xl font-semibold text-slate-900">{card.value}</p>
            <p className="mt-2 text-xs text-slate-500">{card.description}</p>
          </Link>
        ))}
      </div>
    </div>
  );
}
