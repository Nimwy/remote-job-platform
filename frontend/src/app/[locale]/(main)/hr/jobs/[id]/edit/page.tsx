import type { Metadata } from "next";
import { getTranslations } from "next-intl/server";

import { HrJobForm } from "@/components/HrJobForm";
import { Link } from "@/i18n/navigation";
import { getCategories, getHrJob, getTags } from "@/lib/api";
import { cookieHeader, localeRedirect, requireUser } from "@/lib/auth";

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations("jobForm");
  return { title: t("editMetaTitle"), robots: { index: false } };
}

export default async function EditHrJobPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  const user = await requireUser(`/hr/jobs/${id}/edit`);
  if (user.role !== "hr" || user.status !== "active") {
    await localeRedirect("/hr");
  }

  const [t, statusT] = await Promise.all([
    getTranslations("jobForm"),
    getTranslations("status"),
  ]);
  const cookie = await cookieHeader();

  try {
    const [job, categories, tags] = await Promise.all([
      getHrJob(cookie, id),
      getCategories(cookie),
      getTags(cookie),
    ]);

    return (
      <div className="space-y-5">
        <div>
          <Link href="/hr" className="text-sm text-blue-700 hover:underline">
            {t("back")}
          </Link>
          <h1 className="mt-2 text-2xl font-semibold text-slate-900">
            {t("editTitle", { title: job.title })}
          </h1>
          <p className="mt-1 text-sm text-slate-600">
            {t("editHint", { status: statusT(job.status) })}
          </p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-6">
          <HrJobForm mode="edit" job={job} categories={categories} tags={tags} />
        </div>
      </div>
    );
  } catch {
    return (
      <div className="space-y-4">
        <Link href="/hr" className="text-sm text-blue-700 hover:underline">
          {t("back")}
        </Link>
        <div className="rounded-xl border border-slate-200 bg-white p-8 text-center">
          <p className="font-medium text-slate-900">{t("notFoundTitle")}</p>
          <p className="mt-1 text-sm text-slate-600">{t("notFoundBody")}</p>
        </div>
      </div>
    );
  }
}
