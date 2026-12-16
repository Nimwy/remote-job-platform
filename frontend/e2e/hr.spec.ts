import { expect, test } from "@playwright/test";

import {
  ADMIN_EMAIL,
  ADMIN_PASSWORD,
  ensureCategory,
  loginApi,
  loginUi,
  seedApprovedHr,
  uniqueSuffix,
} from "./helpers";

test.describe("HR area", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("HR can log in and sees dashboard", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const seeded = await seedApprovedHr(request);
    try {
      await loginUi(page, seeded.email, seeded.password);
      await expect(page).toHaveURL(/\/vi\/hr$/);
      await expect(page.getByRole("heading", { name: /Xin chào/ })).toBeVisible();
      await expect(page.getByRole("heading", { name: /Danh sách tin tuyển dụng/ })).toBeVisible();
      await expect(page.getByText(/Bạn chưa có tin tuyển dụng nào/)).toBeVisible();
    } finally {
      await seeded.hr.dispose();
    }
  });

  test("HR can create, submit and get a job approved", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    await ensureCategory(request);
    const seeded = await seedApprovedHr(request);
    const title = `E2E HR Job ${uniqueSuffix()}`;

    try {
      await loginUi(page, seeded.email, seeded.password);
      await expect(page).toHaveURL(/\/vi\/hr$/);

      await page.getByRole("link", { name: /Đăng tin mới/ }).click();
      await expect(page).toHaveURL(/\/vi\/hr\/jobs\/new$/);

      await page.locator('input[name="title"]').fill(title);
      await page.locator('select[name="category_id"]').selectOption({ index: 1 });
      await page.locator('input[name="location"]').fill("Vietnam");
      await page.locator('textarea[name="description"]').fill("Mô tả công việc e2e.");
      await page.locator('textarea[name="requirements"]').fill("Yêu cầu công việc e2e.");
      await page.locator('button[type="submit"]').click();

      await expect(page).toHaveURL(/\/vi\/hr$/);
      const row = page.getByRole("row", { name: new RegExp(title) });
      await expect(row).toBeVisible();
      await expect(row).toContainText("Nháp");

      await row.getByRole("button", { name: "Gửi duyệt" }).click();
      await expect(page.getByRole("row", { name: new RegExp(title) })).toContainText("Chờ duyệt");

      const search = await request.get(`/api/admin/jobs?q=${encodeURIComponent(title)}&page_size=20`);
      expect(search.ok()).toBeTruthy();
      const body = (await search.json()) as { items: { id: number; title: string }[] };
      const created = body.items.find((item) => item.title === title);
      expect(created, "job vừa tạo phải có trong danh sách admin").toBeTruthy();

      const approve = await request.post(`/api/admin/jobs/${created!.id}/approve`);
      expect([200, 202]).toContain(approve.status());

      await page.reload();
      await expect(page.getByRole("row", { name: new RegExp(title) })).toContainText("Đã duyệt");
    } finally {
      await seeded.hr.dispose();
    }
  });
});
