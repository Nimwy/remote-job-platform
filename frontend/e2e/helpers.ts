import { request as playwrightRequest, type APIRequestContext, type APIResponse } from "@playwright/test";

export const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL ?? "";
export const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD ?? "";

export const apiBase = process.env.E2E_BASE_URL ?? "http://localhost:3000";

export const E2E_LOCALE = process.env.E2E_LOCALE ?? "vi";

/** Thêm prefix locale vào path nội bộ (path "/" → "/vi"). */
export function lp(path: string): string {
  return `/${E2E_LOCALE}${path === "/" ? "" : path}`;
}

export function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

export function uniqueSuffix(): string {
  return `${Date.now()}${Math.floor(Math.random() * 1000)}`;
}

async function expectOk(response: APIResponse, label: string): Promise<unknown> {
  if (!response.ok()) {
    throw new Error(`${label} failed: HTTP ${response.status()} ${await response.text()}`);
  }
  return response.json();
}

export async function loginApi(
  request: APIRequestContext,
  email: string,
  password: string,
): Promise<Record<string, unknown>> {
  const response = await request.post("/api/auth/login", { data: { email, password } });
  return (await expectOk(response, `login ${email}`)) as Record<string, unknown>;
}

export async function registerHr(
  request: APIRequestContext,
  email: string,
  password: string,
  name = "E2E HR",
  company = "E2E Corp",
): Promise<{ id: number }> {
  const response = await request.post("/api/auth/register", {
    data: { name, email, password, company_name: company },
  });
  return (await expectOk(response, `register ${email}`)) as { id: number };
}

export async function approveHr(request: APIRequestContext, id: number): Promise<void> {
  const response = await request.post(`/api/admin/users/${id}/approve`);
  if (!response.ok() && response.status() !== 202) {
    throw new Error(`approve HR failed: HTTP ${response.status()}`);
  }
}

export async function ensureTag(
  request: APIRequestContext,
  name = `E2E Tag ${uniqueSuffix()}`,
): Promise<{ id: number; name: string; slug: string }> {
  const slug = `e2e-tag-${uniqueSuffix()}`;
  const response = await request.post("/api/admin/tags", { data: { name, slug } });
  return (await expectOk(response, "create tag")) as { id: number; name: string; slug: string };
}

export async function ensureCategory(request: APIRequestContext): Promise<number> {
  const listResponse = await request.get("/api/categories");
  const categories = (await expectOk(listResponse, "list categories")) as { id: number }[];
  if (categories.length > 0) {
    return categories[0].id;
  }
  const createResponse = await request.post("/api/admin/categories", {
    data: { name: "E2E Category", slug: `e2e-category-${uniqueSuffix()}` },
  });
  const created = (await expectOk(createResponse, "create category")) as { id: number };
  return created.id;
}

export type CreatedJob = { id: number; slug: string; title: string };

/**
 * Tạo HR riêng (context cách ly) → duyệt bằng admin context → tạo job → submit → approve.
 * Trả về job và context HR để caller dùng tiếp (caller phải dispose).
 */
export async function seedApprovedJob(
  adminRequest: APIRequestContext,
  title: string,
  options: { tagIds?: number[] } = {},
): Promise<{ job: CreatedJob; hr: APIRequestContext; hrEmail: string; hrPassword: string }> {
  const categoryId = await ensureCategory(adminRequest);

  const hr = await playwrightRequest.newContext({ baseURL: apiBase });
  const hrEmail = `e2e.seed.${uniqueSuffix()}@example.com`;
  const hrPassword = "e2eSecret123";

  const created = await registerHr(hr, hrEmail, hrPassword);
  await approveHr(adminRequest, created.id);
  await loginApi(hr, hrEmail, hrPassword);

  // Chờ projection đồng bộ (auth -> job) tối đa ~30s.
  let job: CreatedJob | null = null;
  for (let attempt = 0; attempt < 30; attempt++) {
    const response = await hr.post("/api/hr/jobs", {
      data: {
        title,
        category_id: categoryId,
        job_type: "fulltime",
        description: "Mô tả công việc cho e2e UI.",
        requirements: "Yêu cầu cho e2e UI.",
        location: "Vietnam",
        timezone: "UTC+7",
        salary_min: 1000,
        salary_max: 2000,
        currency: "USD",
        tag_ids: options.tagIds ?? [],
      },
    });
    if (response.status() === 201) {
      job = (await response.json()) as CreatedJob;
      break;
    }
    await new Promise((resolve) => setTimeout(resolve, 1000));
  }

  if (!job) {
    throw new Error("Không tạo được job sau khi HR được duyệt");
  }

  await expectOk(await hr.post(`/api/hr/jobs/${job.id}/submit`), "submit job");
  await expectOk(await adminRequest.post(`/api/admin/jobs/${job.id}/approve`), "approve job");

  return { job, hr, hrEmail, hrPassword };
}

export async function seedApprovedJobOnly(
  adminRequest: APIRequestContext,
  title: string,
  options: { tagIds?: number[] } = {},
): Promise<CreatedJob> {
  const seeded = await seedApprovedJob(adminRequest, title, options);
  await seeded.hr.dispose();
  return seeded.job;
}

export function jobPath(job: { id: number; slug: string }): string {
  return `/jobs/${job.slug}-${job.id}`;
}
