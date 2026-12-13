/**
 * URL job dạng SEO: `/jobs/{slug}-{id}`.
 * Backend chỉ có endpoint theo id, nên id được lấy từ đoạn số ở cuối.
 */
export function jobPath(job: { id: number; slug?: string | null }): string {
  const slug = job.slug && job.slug.trim() !== "" ? job.slug : "job";
  return `/jobs/${slug}-${job.id}`;
}

/** Nhận cả `react-developer-12` và `12` (URL cũ). */
export function parseJobId(value: string): number | null {
  const match = value.match(/(?:^|-)(\d+)$/);
  if (!match) {
    return null;
  }
  const id = Number(match[1]);
  return Number.isSafeInteger(id) && id > 0 ? id : null;
}

export function jobCanonicalPath(job: { id: number; slug?: string | null }): string {
  return jobPath(job);
}
