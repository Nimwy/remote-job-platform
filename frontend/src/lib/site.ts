export const SITE_URL = (process.env.SITE_URL ?? "http://localhost:3000").replace(/\/$/, "");

export const SITE_NAME = process.env.NEXT_PUBLIC_SITE_NAME ?? "Remote Job Platform";

export const SITE_DESCRIPTION =
  "Tìm việc làm IT remote cho thị trường Việt Nam: lọc theo danh mục, tag, loại hình, lương và múi giờ.";

export function absoluteUrl(path: string, locale?: string): string {
  if (/^https?:\/\//.test(path)) {
    return path;
  }
  const clean = path.startsWith("/") ? path : `/${path}`;
  const prefix = locale ? `/${locale}` : "";
  return `${SITE_URL}${prefix}${clean === "/" ? "" : clean}`;
}

/**
 * Canonical + hreflang cho một trang.
 * next-intl cũng sinh Link header; khai báo ở metadata để crawler đọc trực tiếp.
 */
export function localeAlternates(locale: string, path: string) {
  return {
    canonical: absoluteUrl(path, locale),
    languages: {
      vi: absoluteUrl(path, "vi"),
      en: absoluteUrl(path, "en"),
    },
  };
}
