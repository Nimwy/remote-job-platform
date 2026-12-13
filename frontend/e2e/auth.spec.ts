import { expect, test } from "@playwright/test";

import { E2E_LOCALE, lp } from "./helpers";

test.describe("Auth guards", () => {
  test("anonymous is redirected from /hr to login", async ({ page }) => {
    await page.goto(lp("/hr"));
    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}/login\\?next=%2Fhr`));
    await expect(page.getByRole("heading", { name: "Đăng nhập" })).toBeVisible();
  });

  test("anonymous is redirected from /admin to login", async ({ page }) => {
    await page.goto(lp("/admin"));
    await expect(page).toHaveURL(new RegExp(`/${E2E_LOCALE}/login\\?next=%2Fadmin`));
  });

  test("wrong credentials show an error", async ({ page }) => {
    await page.goto(lp("/login"));
    await page.locator("#email").fill("no-such-user@example.com");
    await page.locator("#password").fill("wrong-password");
    await page.getByRole("button", { name: "Đăng nhập" }).click();

    await expect(page.getByText("Email hoặc mật khẩu không đúng")).toBeVisible();
  });
});
