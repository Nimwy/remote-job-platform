import type { MetadataRoute } from "next";

import { getCategories, getTags, searchJobs } from "@/lib/api";
import { jobPath } from "@/lib/jobUrl";
import { routing } from "@/i18n/routing";
import { absoluteUrl } from "@/lib/site";

export const revalidate = 3600;

const STATIC_PATHS = ["/", "/jobs", "/login", "/register"];

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  const entries: MetadataRoute.Sitemap = [];

  for (const locale of routing.locales) {
    for (const path of STATIC_PATHS) {
      entries.push({
        url: absoluteUrl(path, locale),
        changeFrequency: path === "/" ? "daily" : "monthly",
        priority: path === "/" ? 1 : 0.3,
      });
    }
  }

  try {
    const [page, categories, tags] = await Promise.all([
      searchJobs({ page: 1, page_size: 100 }),
      getCategories(),
      getTags(),
    ]);
    for (const locale of routing.locales) {
      for (const category of categories) {
        entries.push({
          url: absoluteUrl(`/category/${category.slug}`, locale),
          changeFrequency: "weekly",
          priority: 0.7,
        });
      }
      for (const tag of tags) {
        entries.push({
          url: absoluteUrl(`/tag/${tag.slug}`, locale),
          changeFrequency: "weekly",
          priority: 0.6,
        });
      }
    }
    for (const locale of routing.locales) {
      for (const job of page.items) {
        entries.push({
          url: absoluteUrl(jobPath(job), locale),
          lastModified: job.created_at,
          changeFrequency: "weekly",
          priority: 0.8,
        });
      }
    }
  } catch {
    // API không sẵn sàng: vẫn trả sitemap tĩnh thay vì lỗi 500.
  }

  return entries;
}
