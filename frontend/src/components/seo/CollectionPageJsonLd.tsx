import { absoluteUrl, SITE_NAME } from "@/lib/site";
import { jobPath } from "@/lib/jobUrl";
import { jsonLdScript } from "@/components/seo/JobPostingJsonLd";

type CollectionJob = { id: number; slug: string; title: string };

export function CollectionPageJsonLd({
  title,
  description,
  path,
  locale,
  jobs,
}: {
  title: string;
  description: string;
  path: string;
  locale: string;
  jobs: CollectionJob[];
}) {
  const data = {
    "@context": "https://schema.org",
    "@type": "CollectionPage",
    name: title,
    description,
    url: absoluteUrl(path, locale),
    isPartOf: {
      "@type": "WebSite",
      name: SITE_NAME,
      url: absoluteUrl("/", locale),
    },
    mainEntity: {
      "@type": "ItemList",
      numberOfItems: jobs.length,
      itemListElement: jobs.map((job, index) => ({
        "@type": "ListItem",
        position: index + 1,
        name: job.title,
        url: absoluteUrl(jobPath(job), locale),
      })),
    },
  };

  return (
    <script
      type="application/ld+json"
      dangerouslySetInnerHTML={{ __html: jsonLdScript(data) }}
    />
  );
}
