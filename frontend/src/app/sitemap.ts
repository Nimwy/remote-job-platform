import type { MetadataRoute } from "next";

import { searchJobs } from "@/lib/api";
import { jobPath } from "@/lib/jobUrl";
import { absoluteUrl } from "@/lib/site";

export const revalidate = 3600;

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  const entries: MetadataRoute.Sitemap = [
    { url: absoluteUrl("/"), changeFrequency: "daily", priority: 1 },
    { url: absoluteUrl("/login"), changeFrequency: "monthly", priority: 0.3 },
    { url: absoluteUrl("/register"), changeFrequency: "monthly", priority: 0.3 },
  ];

  try {
    const page = await searchJobs({ page: 1, page_size: 100 });
    for (const job of page.items) {
      entries.push({
        url: absoluteUrl(jobPath(job)),
        lastModified: job.created_at,
        changeFrequency: "weekly",
        priority: 0.8,
      });
    }
  } catch {
    // API không sẵn sàng: vẫn trả sitemap tĩnh thay vì lỗi 500.
  }

  return entries;
}
