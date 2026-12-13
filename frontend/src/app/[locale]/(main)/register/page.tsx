import type { Metadata } from "next";
import { getLocale, getTranslations } from "next-intl/server";

import { RegisterForm } from "@/components/RegisterForm";
import { Link } from "@/i18n/navigation";
import { currentUser, localeRedirect } from "@/lib/auth";
import { localeAlternates } from "@/lib/site";

export async function generateMetadata(): Promise<Metadata> {
  const [t, locale] = await Promise.all([getTranslations("auth"), getLocale()]);
  return {
    title: t("registerTitle"),
    alternates: localeAlternates(locale, "/register"),
  };
}

export default async function RegisterPage() {
  const user = await currentUser();
  if (user) {
    await localeRedirect(user.role === "hr" ? "/hr" : "/");
  }

  const t = await getTranslations("auth");

  return (
    <div className="mx-auto max-w-md space-y-5">
      <div>
        <h1 className="text-2xl font-semibold text-slate-900">{t("registerTitle")}</h1>
        <p className="mt-1 text-sm text-slate-600">{t("registerNote")}</p>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white p-6">
        <RegisterForm />
      </div>

      <p className="text-center text-sm text-slate-600">
        {t("haveAccount")}{" "}
        <Link href="/login" className="font-medium text-blue-700 hover:underline">
          {t("loginNow")}
        </Link>
      </p>
    </div>
  );
}
