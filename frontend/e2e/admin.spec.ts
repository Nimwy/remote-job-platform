import { expect, test } from "@playwright/test";

import {
  ADMIN_EMAIL,
  ADMIN_PASSWORD,
  loginApi,
  loginUi,
  seedPendingJob,
  uniqueSuffix,
} from "./helpers";

test.describe("Admin area", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("admin logs in and sees management screens", async ({ page }) => {
    await loginUi(page, ADMIN_EMAIL, ADMIN_PASSWORD);
    await expect(page).toHaveURL(/\/vi\/admin$/);
    await expect(page.getByRole("heading", { name: /Tổng Quan Quản Trị/ })).toBeVisible();

    await page.goto("/vi/admin/users");
    await expect(page.getByRole("heading", { name: /Quản lý HR/ })).toBeVisible();

    await page.goto("/vi/admin/jobs");
    await expect(page.getByRole("heading", { name: /Quản lý tin tuyển dụng/ })).toBeVisible();

    await page.goto("/vi/admin/pending");
    await expect(page.getByRole("heading", { name: /Tin chờ duyệt/ })).toBeVisible();

    await page.goto("/vi/admin/catalog");
    await expect(page.getByRole("heading", { name: /Quản lý catalog/ })).toBeVisible();
  });

  test("admin approves a pending job", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const title = `E2E Pending Job ${uniqueSuffix()}`;
    await seedPendingJob(request, title);

    await loginUi(page, ADMIN_EMAIL, ADMIN_PASSWORD);
    await expect(page).toHaveURL(/\/vi\/admin$/);
    await page.goto("/vi/admin/pending");
    await expect(page.getByRole("heading", { name: /Tin chờ duyệt/ })).toBeVisible();

    const heading = page.getByRole("heading", { name: title });
    await expect(heading).toBeVisible();
    await heading
      .locator('xpath=ancestor::div[contains(@class,"rounded-2xl")]')
      .getByRole("button", { name: "Phê duyệt" })
      .click();

    await expect(page.getByRole("heading", { name: title })).toBeHidden();
  });
});
