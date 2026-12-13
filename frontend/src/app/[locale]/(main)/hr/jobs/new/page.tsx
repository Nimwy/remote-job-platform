import type { Metadata } from "next";
import { getTranslations } from "next-intl/server";

import { HrJobForm } from "@/components/HrJobForm";
import { Link } from "@/i18n/navigation";
import { getCategories, getTags } from "@/lib/api";
import { cookieHeader, localeRedirect, requireUser } from "@/lib/auth";

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations("jobForm");
  return { title: t("createTitle"), robots: { index: false } };
}

export default async function NewHrJobPage() {
  const user = await requireUser("/hr/jobs/new");
  if (user.role !== "hr" || user.status !== "active") {
    await localeRedirect("/hr");
  }

  const t = await getTranslations("jobForm");
  const cookie = await cookieHeader();
  const [categories, tags] = await Promise.all([getCategories(cookie), getTags(cookie)]);

  return (
    <div className="space-y-5">
      <div>
        <Link href="/hr" className="text-sm text-blue-700 hover:underline">
          {t("back")}
        </Link>
        <h1 className="mt-2 text-2xl font-semibold text-slate-900">{t("createTitle")}</h1>
        <p className="mt-1 text-sm text-slate-600">{t("createHint")}</p>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white p-6">
        <HrJobForm mode="create" categories={categories} tags={tags} />
      </div>
    </div>
  );
}
