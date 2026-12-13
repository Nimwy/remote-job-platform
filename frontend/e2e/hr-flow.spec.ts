import { expect, test } from "@playwright/test";

import {
  ADMIN_EMAIL,
  ADMIN_PASSWORD,
  E2E_LOCALE,
  approveHr,
  lp,
  ensureCategory,
  loginApi,
  registerHr,
  uniqueSuffix,
} from "./helpers";

test.describe("HR flow", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("HR creates a job, sees status change after approval", async ({ page, request }) => {
    const suffix = uniqueSuffix();
    const hrEmail = `e2e.ui.${suffix}@example.com`;
    const hrPassword = "e2eSecret123";
    const jobTitle = `E2E HR Job ${suffix}`;

    // Chuẩn bị: tạo + duyệt HR qua API (Admin đã seed sẵn).
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    await ensureCategory(request);
    const hr = await registerHr(request, hrEmail, hrPassword);
    await approveHr(request, hr.id);

    // Đăng nhập bằng UI.
    await page.goto(lp("/login"));
    await page.locator("#email").fill(hrEmail);
    await page.locator("#password").fill(hrPassword);
    await page.getByRole("button", { name: "Đăng nhập" }).click();

    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}/hr$`));
    await expect(page.getByRole("heading", { name: /Xin chào/ })).toBeVisible();

    // Tạo tin qua form.
    await page.getByRole("link", { name: "+ Đăng tin mới" }).click();
    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}/hr/jobs/new$`));

    await page.locator("#title").fill(jobTitle);
    await page.locator("#description").fill("Mô tả tạo bởi Playwright.");
    await page.locator("#requirements").fill("Yêu cầu tạo bởi Playwright.");
    await page.locator("#location").fill("Vietnam");
    await page.locator("#salary_min").fill("1000");
    await page.locator("#salary_max").fill("2000");
    await page.getByRole("button", { name: "Tạo tin (nháp)" }).click();

    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}/hr(\\?.*)?$`));
    const row = page.getByRole("row", { name: new RegExp(jobTitle) });
    await expect(row).toBeVisible();
    await expect(row.getByText("Nháp")).toBeVisible();

    // Gửi duyệt.
    await row.getByRole("button", { name: "Gửi duyệt" }).click();
    await expect(page.getByRole("row", { name: new RegExp(jobTitle) }))
      .toContainText("Chờ duyệt");

    // Admin duyệt qua API rồi refresh.
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const search = await request.get(
      `/api/admin/jobs?q=${encodeURIComponent(jobTitle)}&page_size=20`,
    );
    expect(search.ok()).toBeTruthy();
    const body = (await search.json()) as { items: { id: number; title: string }[] };
    const created = body.items.find((item) => item.title === jobTitle);
    expect(created, "job vừa tạo phải có trong danh sách admin").toBeTruthy();

    const approve = await request.post(`/api/admin/jobs/${created!.id}/approve`);
    expect([200, 202]).toContain(approve.status());

    await page.reload();
    await expect(page.getByRole("row", { name: new RegExp(jobTitle) }))
      .toContainText("Đang hiển thị");
  });
});
