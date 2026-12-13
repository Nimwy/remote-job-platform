import { jsonLdScript } from "@/components/seo/JobPostingJsonLd";
import { absoluteUrl, SITE_NAME } from "@/lib/site";
import { jobPath } from "@/lib/jobUrl";
import type { JobDetail } from "@/types/api";

export function JobBreadcrumbJsonLd({ job, locale }: { job: JobDetail; locale: string }) {
  const data = {
    "@context": "https://schema.org",
    "@type": "BreadcrumbList",
    itemListElement: [
      {
        "@type": "ListItem",
        position: 1,
        name: SITE_NAME,
        item: absoluteUrl("/", locale),
      },
      {
        "@type": "ListItem",
        position: 2,
        name: job.title,
        item: absoluteUrl(jobPath(job), locale),
      },
    ],
  };

  return (
    <script
      type="application/ld+json"
      dangerouslySetInnerHTML={{ __html: jsonLdScript(data) }}
    />
  );
}

export function JobListJsonLd({ jobs, locale }: { jobs: { id: number; slug: string; title: string }[]; locale: string }) {
  if (jobs.length === 0) {
    return null;
  }

  const data = {
    "@context": "https://schema.org",
    "@type": "ItemList",
    itemListElement: jobs.map((job, index) => ({
      "@type": "ListItem",
      position: index + 1,
      name: job.title,
      url: absoluteUrl(jobPath(job), locale),
    })),
  };

  return (
    <script
      type="application/ld+json"
      dangerouslySetInnerHTML={{ __html: jsonLdScript(data) }}
    />
  );
}
