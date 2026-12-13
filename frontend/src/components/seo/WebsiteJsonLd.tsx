import { getLocale } from "next-intl/server";

import { SITE_DESCRIPTION, SITE_NAME, absoluteUrl } from "@/lib/site";
import { jsonLdScript } from "@/components/seo/JobPostingJsonLd";

export async function WebsiteJsonLd() {
  const locale = await getLocale();
  const base = absoluteUrl("/", locale);

  const data = {
    "@context": "https://schema.org",
    "@type": "WebSite",
    name: SITE_NAME,
    url: base,
    description: SITE_DESCRIPTION,
    potentialAction: {
      "@type": "SearchAction",
      target: `${base}/?q={search_term_string}`,
      "query-input": "required name=search_term_string",
    },
  };

  return (
    <script
      type="application/ld+json"
      dangerouslySetInnerHTML={{ __html: jsonLdScript(data) }}
    />
  );
}
