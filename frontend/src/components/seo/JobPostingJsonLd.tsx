import type { JobDetail } from "@/types/api";
import { absoluteUrl } from "@/lib/site";
import { jobPath } from "@/lib/jobUrl";

const EMPLOYMENT_TYPE: Record<string, string> = {
  fulltime: "FULL_TIME",
  parttime: "PART_TIME",
  contract: "CONTRACTOR",
  freelance: "OTHER",
};

function escapeHtml(value: string): string {
  return value
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
}

/** JSON-LD an toàn khi nhúng vào <script> (tránh đóng thẻ sớm). */
export function jsonLdScript(data: unknown): string {
  return JSON.stringify(data).replace(/</g, "\\u003c");
}

export function JobPostingJsonLd({ job, locale }: { job: JobDetail; locale: string }) {
  const data: Record<string, unknown> = {
    "@context": "https://schema.org",
    "@type": "JobPosting",
    title: job.title,
    description: `<p>${escapeHtml(job.description)}</p><p>${escapeHtml(job.requirements)}</p>`,
    datePosted: job.created_at,
    employmentType: EMPLOYMENT_TYPE[job.job_type] ?? "OTHER",
    hiringOrganization: {
      "@type": "Organization",
      name: job.company_name,
    },
    jobLocationType: "TELECOMMUTE",
    applicantLocationRequirements: {
      "@type": "Country",
      name: job.location ?? "Vietnam",
    },
    directApply: false,
    url: absoluteUrl(jobPath(job), locale),
    identifier: {
      "@type": "PropertyValue",
      name: "Remote Job Platform",
      value: String(job.id),
    },
  };

  if (job.expires_at) {
    data.validThrough = job.expires_at;
  }

  if (job.salary_min !== null || job.salary_max !== null) {
    data.baseSalary = {
      "@type": "MonetaryAmount",
      currency: job.currency ?? "USD",
      value: {
        "@type": "QuantitativeValue",
        ...(job.salary_min !== null ? { minValue: job.salary_min } : {}),
        ...(job.salary_max !== null ? { maxValue: job.salary_max } : {}),
        unitText: "MONTH",
      },
    };
  }

  return (
    <script
      type="application/ld+json"
      dangerouslySetInnerHTML={{ __html: jsonLdScript(data) }}
    />
  );
}
