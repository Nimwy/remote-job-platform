import { getTranslations } from "next-intl/server";

import { Link } from "@/i18n/navigation";

type SearchParams = Record<string, string | string[] | undefined>;

function buildHref(searchParams: SearchParams, page: number, basePath: string): string {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(searchParams)) {
    if (key === "page" || typeof value !== "string" || value === "") {
      continue;
    }
    query.set(key, value);
  }
  query.set("page", String(page));
  return `${basePath}?${query.toString()}`;
}

export async function Pagination({
  page,
  totalPages,
  searchParams,
  basePath = "/",
}: {
  page: number;
  totalPages: number;
  searchParams: SearchParams;
  basePath?: string;
}) {
  if (totalPages <= 1) {
    return null;
  }

  const t = await getTranslations("pagination");

  return (
    <nav className="mt-6 flex items-center justify-between text-sm">
      <div>
        {page > 1 ? (
          <Link
            href={buildHref(searchParams, page - 1, basePath)}
            className="rounded-lg border border-slate-300 bg-white px-3 py-2 hover:border-slate-400"
          >
            {t("previous")}
          </Link>
        ) : null}
      </div>

      <span className="text-slate-600">
        {t("page", { page, total: totalPages })}
      </span>

      <div>
        {page < totalPages ? (
          <Link
            href={buildHref(searchParams, page + 1, basePath)}
            className="rounded-lg border border-slate-300 bg-white px-3 py-2 hover:border-slate-400"
          >
            {t("next")}
          </Link>
        ) : null}
      </div>
    </nav>
  );
}
