import type { Metadata } from "next";
import { getTranslations } from "next-intl/server";

import { CatalogManager } from "@/components/admin/CatalogManager";
import { Link } from "@/i18n/navigation";
import { ApiError, getAdminCategories, getAdminTags } from "@/lib/api";
import { cookieHeader, requireAdmin } from "@/lib/auth";

export async function generateMetadata(): Promise<Metadata> {
  const t = await getTranslations("admin");
  return { title: t("catalogTitle"), robots: { index: false } };
}

export default async function AdminCatalogPage() {
  await requireAdmin("/admin/catalog");
  const t = await getTranslations("admin");
  const cookie = await cookieHeader();

  try {
    const [categories, tags] = await Promise.all([
      getAdminCategories(cookie),
      getAdminTags(cookie),
    ]);

    return (
      <div className="space-y-5">
        <div>
          <Link href="/admin" className="text-sm text-blue-700 hover:underline">
            ← {t("title")}
          </Link>
          <h1 className="mt-2 text-2xl font-semibold text-slate-900">{t("catalogTitle")}</h1>
          <p className="mt-1 text-sm text-slate-600">{t("catalogHint")}</p>
        </div>

        <CatalogManager categories={categories} tags={tags} />
      </div>
    );
  } catch (caught) {
    const message = caught instanceof ApiError ? `${caught.message} (${caught.code})` : t("loadError");
    return (
      <div className="rounded-xl border border-red-200 bg-red-50 p-6 text-sm text-red-700">
        <p className="font-medium">{t("loadCatalogError")}</p>
        <p className="mt-1">{message}</p>
      </div>
    );
  }
}
