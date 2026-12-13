import type { Metadata } from "next";
import { getTranslations } from "next-intl/server";

import { HrProfileForm } from "@/components/HrProfileForm";
import { Link } from "@/i18n/navigation";
import { ApiError, getHrProfile } from "@/lib/api";
import { cookieHeader, localeRedirect, requireUser } from "@/lib/auth";

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations("profile");
  return { title: t("title"), robots: { index: false } };
}

export default async function HrProfilePage() {
  const user = await requireUser("/hr/profile");
  if (user.role !== "hr") {
    await localeRedirect("/hr/not-allowed");
  }
  if (user.status !== "active") {
    await localeRedirect("/hr");
  }

  const [t, cookie] = await Promise.all([getTranslations("profile"), cookieHeader()]);

  try {
    const profile = await getHrProfile(cookie);
    return (
      <div className="space-y-5">
        <div>
          <Link href="/hr" className="text-sm text-blue-700 hover:underline">
            {t("back")}
          </Link>
          <h1 className="mt-2 text-2xl font-semibold text-slate-900">{t("title")}</h1>
          <p className="mt-1 text-sm text-slate-600">{t("subtitle")}</p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-6">
          <HrProfileForm profile={profile} />
        </div>
      </div>
    );
  } catch (caught) {
    const message =
      caught instanceof ApiError ? `${caught.message} (${caught.code})` : t("loadError");
    return (
      <div className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
        <p className="font-medium">{t("loadError")}</p>
        <p className="mt-1">{message}</p>
      </div>
    );
  }
}
