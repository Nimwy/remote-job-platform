import { request as playwrightRequest, type APIRequestContext, type APIResponse, type Page } from "@playwright/test";

export const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL ?? "";
export const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD ?? "";

export const apiBase = (process.env.E2E_BASE_URL ?? "http://localhost:3000").replace(/\/+$/, "");

export function uniqueSuffix(): string {
  return `${Date.now()}${Math.floor(Math.random() * 1000)}`;
}

async function expectOk(response: APIResponse, label: string): Promise<unknown> {
  if (!response.ok()) {
    throw new Error(`${label} failed: HTTP ${response.status()} ${await response.text()}`);
  }
  return response.json();
}

export async function loginUi(page: Page, email: string, password: string): Promise<void> {
  await page.goto("/login");
  await page.locator('input[type="email"]').fill(email);
  await page.locator('input[type="password"]').fill(password);
  await page.locator('button[type="submit"]').click();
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

export type SeededHr = {
  hr: APIRequestContext;
  id: number;
  email: string;
  password: string;
  name: string;
};

/**
 * Tạo HR riêng, duyệt bằng admin context, đăng nhập bằng context HR và chờ projection
 * sang job-service sẵn sàng (HR API trả 200).
 */
export async function seedApprovedHr(
  adminRequest: APIRequestContext,
  options: { name?: string; company?: string } = {},
): Promise<SeededHr> {
  const suffix = uniqueSuffix();
  const email = `e2e.hr.${suffix}@example.com`;
  const password = "e2eSecret123";
  const name = options.name ?? `E2E HR ${suffix}`;
  const hr = await playwrightRequest.newContext({ baseURL: apiBase });

  const created = await registerHr(hr, email, password, name, options.company ?? "E2E Corp");
  await approveHr(adminRequest, created.id);
  await loginApi(hr, email, password);

  for (let attempt = 0; attempt < 30; attempt++) {
    const check = await hr.get("/api/hr/jobs?page=1&page_size=1");
    if (check.ok()) {
      return { hr, id: created.id, email, password, name };
    }
    await new Promise((resolve) => setTimeout(resolve, 1000));
  }

  await hr.dispose();
  throw new Error("HR projection chưa sẵn sàng sau khi duyệt");
}

export type CreatedJob = { id: number; slug: string; title: string };

async function createJobForHr(
  hr: APIRequestContext,
  categoryId: number,
  title: string,
): Promise<CreatedJob> {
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
      tag_ids: [],
    },
  });
  return (await expectOk(response, "create job")) as CreatedJob;
}

export async function seedApprovedJob(
  adminRequest: APIRequestContext,
  title: string,
  options: { company?: string } = {},
): Promise<CreatedJob> {
  const categoryId = await ensureCategory(adminRequest);
  const seeded = await seedApprovedHr(adminRequest, { company: options.company });
  try {
    const job = await createJobForHr(seeded.hr, categoryId, title);
    await expectOk(await seeded.hr.post(`/api/hr/jobs/${job.id}/submit`), "submit job");

    const search = await adminRequest.get(
      `/api/admin/jobs?q=${encodeURIComponent(title)}&page_size=20`,
    );
    const body = (await expectOk(search, "search pending job")) as {
      items: { id: number; title: string }[];
    };
    const pending = body.items.find((item) => item.title === title);
    if (!pending) {
      throw new Error(`Không tìm thấy job ${title} trong danh sách admin`);
    }
    const approve = await adminRequest.post(`/api/admin/jobs/${pending.id}/approve`);
    if (!approve.ok() && approve.status() !== 202) {
      throw new Error(`approve job failed: HTTP ${approve.status()}`);
    }
    return job;
  } finally {
    await seeded.hr.dispose();
  }
}

export async function seedPendingJob(
  adminRequest: APIRequestContext,
  title: string,
): Promise<CreatedJob> {
  const categoryId = await ensureCategory(adminRequest);
  const seeded = await seedApprovedHr(adminRequest);
  try {
    const job = await createJobForHr(seeded.hr, categoryId, title);
    await expectOk(await seeded.hr.post(`/api/hr/jobs/${job.id}/submit`), "submit job");
    return job;
  } finally {
    await seeded.hr.dispose();
  }
}
