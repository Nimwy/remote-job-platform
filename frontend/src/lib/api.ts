import type {
  AdminJob,
  AdminUser,
  ApiErrorBody,
  CatalogCategory,
  ChatRequestPayload,
  ChatResponse,
  ContactInfo,
  CurrentUser,
  HrJob,
  HrProfile,
  HrStats,
  JobDetail,
  JobListItem,
  PageResponse,
  Tag,
} from "@/types/api";

const API_BASE = process.env.API_INTERNAL_URL ?? "http://localhost:8080";
const AUTH_BASE = process.env.AUTH_INTERNAL_URL ?? "http://localhost:8081";

let sessionExpiredHandler: (() => void) | null = null;

/** Component trong layout đăng ký redirect locale-aware khi phiên hết hạn. */
export function setSessionExpiredHandler(handler: (() => void) | null) {
  sessionExpiredHandler = handler;
}

function isAuthAttempt(path: string): boolean {
  return (
    path.startsWith("/api/auth/login") ||
    path.startsWith("/api/auth/register") ||
    path.startsWith("/api/auth/refresh") ||
    path.startsWith("/api/auth/google")
  );
}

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

async function parseError(response: Response): Promise<ApiError> {
  let body: ApiErrorBody | null = null;
  try {
    body = (await response.json()) as ApiErrorBody;
  } catch {
    // body không phải JSON
  }
  return new ApiError(
    response.status,
    body?.error?.code ?? `http_${response.status}`,
    body?.error?.message ?? "Đã xảy ra lỗi",
    body?.error?.details ?? [],
  );
}

/** GET ở server component: gọi trực tiếp service và chuyển tiếp cookie. */
async function serverGetFrom<T>(base: string, path: string, cookie?: string): Promise<T> {
  let response: Response;
  try {
    response = await fetch(`${base}${path}`, {
      cache: "no-store",
      headers: cookie ? { cookie } : undefined,
    });
  } catch {
    throw new ApiError(0, "network.unreachable",
      "Không kết nối được tới máy chủ. Vui lòng thử lại sau.");
  }

  if (!response.ok) {
    throw await parseError(response);
  }
  return (await response.json()) as T;
}

/** GET tới job-service (mặc định). */
export function serverGet<T>(path: string, cookie?: string): Promise<T> {
  return serverGetFrom<T>(API_BASE, path, cookie);
}

/** GET tới auth-service (user, session). */
export function serverGetAuth<T>(path: string, cookie?: string): Promise<T> {
  return serverGetFrom<T>(AUTH_BASE, path, cookie);
}

/** POST/PATCH/DELETE ở client: dùng đường dẫn tương đối để cookie same-origin. */
async function clientSend<T>(method: string, path: string, body?: unknown): Promise<T> {
  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers: body === undefined ? undefined : { "Content-Type": "application/json" },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, "network.unreachable",
      "Không kết nối được tới máy chủ. Vui lòng thử lại sau.");
  }

  if (!response.ok) {
    if (response.status === 401 && !isAuthAttempt(path)) {
      sessionExpiredHandler?.();
    }
    throw await parseError(response);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

// --- Public ---

export function sendChat(input: ChatRequestPayload): Promise<ChatResponse> {
  return clientSend<ChatResponse>("POST", "/api/chat", input);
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

export function searchJobs(
  params: JobSearchParams,
  cookie?: string,
): Promise<PageResponse<JobListItem>> {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && String(value).trim() !== "") {
      query.set(key, String(value));
    }
  }
  const suffix = query.toString();
  return serverGet<PageResponse<JobListItem>>(`/api/jobs${suffix ? `?${suffix}` : ""}`, cookie);
}

export function getJob(id: number | string, cookie?: string): Promise<JobDetail> {
  return serverGet<JobDetail>(`/api/jobs/${id}`, cookie);
}

export function getCategories(cookie?: string): Promise<CatalogCategory[]> {
  return serverGet<CatalogCategory[]>("/api/categories", cookie);
}

export function getTags(cookie?: string): Promise<Tag[]> {
  return serverGet<Tag[]>("/api/tags", cookie);
}

// --- Auth ---

export function login(email: string, password: string): Promise<CurrentUser> {
  return clientSend<CurrentUser>("POST", "/api/auth/login", { email, password });
}

export function registerHr(input: {
  name: string;
  email: string;
  password: string;
  company_name: string;
}): Promise<CurrentUser> {
  return clientSend<CurrentUser>("POST", "/api/auth/register", input);
}

export function logout(): Promise<{ detail: string }> {
  return clientSend<{ detail: string }>("POST", "/api/auth/logout");
}

export function getMe(cookie?: string): Promise<CurrentUser> {
  return serverGetAuth<CurrentUser>("/api/auth/me", cookie);
}

// --- HR ---

export type HrProfileInput = {
  name?: string;
  company_name?: string;
  avatar?: string | null;
  contacts?: ContactInfo[];
};

export function getHrProfile(cookie?: string): Promise<HrProfile> {
  return serverGetAuth<HrProfile>("/api/hr/profile", cookie);
}

export function updateHrProfile(input: HrProfileInput): Promise<HrProfile> {
  return clientSend<HrProfile>("PATCH", "/api/hr/profile", input);
}

export function getHrJobs(
  cookie: string,
  status?: string,
  page = 1,
  pageSize = 20,
): Promise<PageResponse<HrJob>> {
  const query = new URLSearchParams({ page: String(page), page_size: String(pageSize) });
  if (status) {
    query.set("status", status);
  }
  return serverGet<PageResponse<HrJob>>(`/api/hr/jobs?${query.toString()}`, cookie);
}

export function getHrStats(cookie: string): Promise<HrStats> {
  return serverGet<HrStats>("/api/hr/jobs/stats", cookie);
}

export function getHrJob(cookie: string, id: number | string): Promise<HrJob> {
  return serverGet<HrJob>(`/api/hr/jobs/${id}`, cookie);
}

export type HrJobInput = {
  title: string;
  category_id: number;
  job_type: string;
  description: string;
  requirements: string;
  location: string;
  timezone?: string | null;
  salary_min?: number | null;
  salary_max?: number | null;
  currency?: string | null;
  expires_at?: string | null;
  tag_ids?: number[];
};

export function createHrJob(input: HrJobInput): Promise<HrJob> {
  return clientSend<HrJob>("POST", "/api/hr/jobs", input);
}

export function updateHrJob(id: number, input: HrJobInput): Promise<HrJob> {
  return clientSend<HrJob>("PATCH", `/api/hr/jobs/${id}`, input);
}

export function submitHrJob(id: number): Promise<HrJob> {
  return clientSend<HrJob>("POST", `/api/hr/jobs/${id}/submit`);
}

export function closeHrJob(id: number): Promise<HrJob> {
  return clientSend<HrJob>("POST", `/api/hr/jobs/${id}/close`);
}

export function deleteHrJob(id: number): Promise<void> {
  return clientSend<void>("DELETE", `/api/hr/jobs/${id}`);
}

// --- Admin ---

export function getAdminUsers(
  cookie: string,
  params: { search?: string; status?: string; page?: number; page_size?: number },
): Promise<PageResponse<AdminUser>> {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && String(value).trim() !== "") {
      query.set(key, String(value));
    }
  }
  const suffix = query.toString();
  return serverGetAuth<PageResponse<AdminUser>>(
    `/api/admin/users${suffix ? `?${suffix}` : ""}`,
    cookie,
  );
}

export function approveHrUser(id: number): Promise<AdminUser> {
  return clientSend<AdminUser>("POST", `/api/admin/users/${id}/approve`);
}

export function blockHrUser(id: number): Promise<AdminUser> {
  return clientSend<AdminUser>("POST", `/api/admin/users/${id}/block`);
}

export function unblockHrUser(id: number): Promise<AdminUser> {
  return clientSend<AdminUser>("POST", `/api/admin/users/${id}/unblock`);
}

export function getAdminJobs(
  cookie: string,
  params: {
    status?: string;
    q?: string;
    hr_id?: number | string;
    category_id?: number | string;
    page?: number;
    page_size?: number;
  },
): Promise<PageResponse<AdminJob>> {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && String(value).trim() !== "") {
      query.set(key, String(value));
    }
  }
  const suffix = query.toString();
  return serverGet<PageResponse<AdminJob>>(`/api/admin/jobs${suffix ? `?${suffix}` : ""}`, cookie);
}

export function approveJob(id: number): Promise<AdminJob> {
  return clientSend<AdminJob>("POST", `/api/admin/jobs/${id}/approve`);
}

export function rejectJob(id: number, reason: string): Promise<AdminJob> {
  return clientSend<AdminJob>("POST", `/api/admin/jobs/${id}/reject`, { reason });
}

export function hideJob(id: number): Promise<AdminJob> {
  return clientSend<AdminJob>("POST", `/api/admin/jobs/${id}/hide`);
}

export function unhideJob(id: number): Promise<AdminJob> {
  return clientSend<AdminJob>("POST", `/api/admin/jobs/${id}/unhide`);
}

export function deleteAdminJob(id: number): Promise<void> {
  return clientSend<void>("DELETE", `/api/admin/jobs/${id}`);
}

export function getAdminCategories(cookie: string): Promise<CatalogCategory[]> {
  return serverGet<CatalogCategory[]>("/api/admin/categories", cookie);
}

export function getAdminTags(cookie: string): Promise<Tag[]> {
  return serverGet<Tag[]>("/api/admin/tags", cookie);
}

export function createCategory(input: {
  name: string;
  slug?: string | null;
  sort_order?: number;
}): Promise<CatalogCategory> {
  return clientSend<CatalogCategory>("POST", "/api/admin/categories", input);
}

export function updateCategory(
  id: number,
  input: { name?: string; slug?: string; sort_order?: number; is_active?: boolean },
): Promise<CatalogCategory> {
  return clientSend<CatalogCategory>("PATCH", `/api/admin/categories/${id}`, input);
}

export function deactivateCategory(id: number): Promise<CatalogCategory> {
  return clientSend<CatalogCategory>("POST", `/api/admin/categories/${id}/deactivate`);
}

export function createTag(input: { name: string; slug?: string | null }): Promise<Tag> {
  return clientSend<Tag>("POST", "/api/admin/tags", input);
}

export function updateTag(
  id: number,
  input: { name?: string; slug?: string; is_active?: boolean },
): Promise<Tag> {
  return clientSend<Tag>("PATCH", `/api/admin/tags/${id}`, input);
}

export function deactivateTag(id: number): Promise<Tag> {
  return clientSend<Tag>("POST", `/api/admin/tags/${id}/deactivate`);
}
