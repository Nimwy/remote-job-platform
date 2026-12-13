import type {
  ApiErrorBody,
  CatalogCategory,
  JobDetail,
  JobListItem,
  PageResponse,
  Tag,
} from "@/types/api";

const API_BASE = process.env.API_INTERNAL_URL ?? "http://localhost:8080";

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details: { field: string; reason: string }[];

  constructor(status: number, code: string, message: string,
              details: { field: string; reason: string }[] = []) {
    super(message);
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

async function getJson<T>(path: string): Promise<T> {
  let response: Response;
  try {
    response = await fetch(`${API_BASE}${path}`, { cache: "no-store" });
  } catch {
    throw new ApiError(0, "network.unreachable",
      "Không kết nối được tới máy chủ. Vui lòng thử lại sau.");
  }

  if (!response.ok) {
    let body: ApiErrorBody | null = null;
    try {
      body = (await response.json()) as ApiErrorBody;
    } catch {
      // body không phải JSON
    }
    throw new ApiError(
      response.status,
      body?.error?.code ?? `http_${response.status}`,
      body?.error?.message ?? "Đã xảy ra lỗi",
      body?.error?.details ?? [],
    );
  }

  return (await response.json()) as T;
}

export type JobSearchParams = {
  q?: string;
  category?: string;
  tags?: string;
  job_type?: string;
  salary_min?: string;
  salary_max?: string;
  location?: string;
  timezone?: string;
  page?: number;
  page_size?: number;
};

export function searchJobs(params: JobSearchParams): Promise<PageResponse<JobListItem>> {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && String(value).trim() !== "") {
      query.set(key, String(value));
    }
  }
  const suffix = query.toString();
  return getJson<PageResponse<JobListItem>>(`/api/jobs${suffix ? `?${suffix}` : ""}`);
}

export function getJob(id: number | string): Promise<JobDetail> {
  return getJson<JobDetail>(`/api/jobs/${id}`);
}

export function getCategories(): Promise<CatalogCategory[]> {
  return getJson<CatalogCategory[]>("/api/categories");
}

export function getTags(): Promise<Tag[]> {
  return getJson<Tag[]>("/api/tags");
}
