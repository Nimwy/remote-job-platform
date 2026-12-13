export const SITE_URL = (process.env.SITE_URL ?? "http://localhost:3000").replace(/\/$/, "");

export const SITE_NAME = process.env.NEXT_PUBLIC_SITE_NAME ?? "Remote Job Platform";

export const SITE_DESCRIPTION =
  "Tìm việc làm IT remote cho thị trường Việt Nam: lọc theo danh mục, tag, loại hình, lương và múi giờ.";

export function absoluteUrl(path: string): string {
  if (/^https?:\/\//.test(path)) {
    return path;
  }
  return `${SITE_URL}${path.startsWith("/") ? "" : "/"}${path}`;
}
