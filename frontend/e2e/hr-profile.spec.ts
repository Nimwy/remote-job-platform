import { expect, test } from "@playwright/test";

import {
  ADMIN_EMAIL,
  ADMIN_PASSWORD,
  approveHr,
  loginApi,
  lp,
  registerHr,
  uniqueSuffix,
} from "./helpers";

test.describe("HR profile", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("HR updates profile and contact channels", async ({ page, request }) => {
    const suffix = uniqueSuffix();
    const email = `e2e.profile.${suffix}@example.com`;
    const password = "e2eSecret123";

    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const hr = await registerHr(request, email, password);
    await approveHr(request, hr.id);

    await page.goto(lp("/login"));
    await page.locator("#email").fill(email);
    await page.locator("#password").fill(password);
    await page.getByRole("button", { name: "Đăng nhập" }).click();
    await expect(page).toHaveURL(new RegExp(`/vi/hr$`));

    await page.goto(lp("/hr/profile"));
    await expect(page.getByRole("heading", { level: 1, name: "Hồ sơ HR" })).toBeVisible();

    await page.locator("#name").fill("E2E HR Updated");
    await page.locator("#company_name").fill("Updated Corp");
    await page.locator("#avatar").fill("https://cdn.example.com/e2e-avatar.png");

    await page.getByRole("button", { name: "Thêm kênh liên hệ" }).click();
    await page.locator("#contact-channel-0").selectOption("email");
    await page.locator("#contact-value-0").fill(`contact.${suffix}@example.com`);

    await page.getByRole("button", { name: "Lưu hồ sơ" }).click();
    await expect(page.getByText("Đã lưu hồ sơ")).toBeVisible();

    await page.reload();
    await expect(page.locator("#name")).toHaveValue("E2E HR Updated");
    await expect(page.locator("#company_name")).toHaveValue("Updated Corp");
    await expect(page.locator("#avatar")).toHaveValue("https://cdn.example.com/e2e-avatar.png");
    await expect(page.locator("#contact-value-0")).toHaveValue(`contact.${suffix}@example.com`);
  });
});
