import { expect, test } from "@playwright/test";

import { ADMIN_EMAIL, ADMIN_PASSWORD, loginApi, loginUi, seedApprovedHr } from "./helpers";

test.describe("Auth", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("login as admin shows admin dashboard", async ({ page }) => {
    await loginUi(page, ADMIN_EMAIL, ADMIN_PASSWORD);
    await expect(page).toHaveURL(/\/vi\/admin$/);
    await expect(page.getByRole("heading", { name: /Tổng Quan Quản Trị/ })).toBeVisible();
  });

  test("login as HR shows HR dashboard", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const seeded = await seedApprovedHr(request);
    try {
      await loginUi(page, seeded.email, seeded.password);
      await expect(page).toHaveURL(/\/vi\/hr$/);
      await expect(page.getByRole("heading", { name: /Xin chào/ })).toBeVisible();
      await expect(page.getByRole("heading", { name: /Danh sách tin tuyển dụng/ })).toBeVisible();
    } finally {
      await seeded.hr.dispose();
    }
  });

  test("login with wrong password shows error", async ({ page }) => {
    await loginUi(page, ADMIN_EMAIL, "wrong-password");
    await expect(page.getByText(/Email hoặc mật khẩu không đúng/)).toBeVisible();
  });

  test("protected route redirects to login", async ({ page }) => {
    await page.goto("/admin");
    await expect(page).toHaveURL(/\/vi\/login/);
  });
});
