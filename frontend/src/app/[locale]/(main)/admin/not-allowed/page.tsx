import type { Metadata } from "next";
import { getTranslations } from "next-intl/server";

import { Link } from "@/i18n/navigation";

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations("admin");
  return { title: t("notAllowedTitle"), robots: { index: false } };
}

export default async function AdminNotAllowedPage() {
  const t = await getTranslations("admin");

  return (
    <div className="mx-auto max-w-lg rounded-xl border border-amber-200 bg-amber-50 p-6 text-sm text-amber-900">
      <p className="font-medium">{t("adminOnlyTitle")}</p>
      <p className="mt-2">{t("adminOnlyBody")}</p>
      <Link href="/" className="mt-3 inline-block font-medium underline">
        {t("backHome")}
      </Link>
    </div>
  );
}
