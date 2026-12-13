import { expect, test } from "@playwright/test";

import {
  ADMIN_EMAIL,
  ADMIN_PASSWORD,
  E2E_LOCALE,
  escapeRegExp,
  jobPath,
  lp,
  loginApi,
  seedApprovedJobOnly,
  uniqueSuffix,
} from "./helpers";

test.describe("Public pages", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("home lists approved job and links to slug URL", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const title = `E2E Public Job ${uniqueSuffix()}`;
    const job = await seedApprovedJobOnly(request, title);

    await page.goto(lp("/"));
    const card = page.getByRole("link", { name: title });
    await expect(card).toBeVisible();
    await expect(card).toHaveAttribute("href", lp(jobPath(job)));

    await card.click();
    await expect(page).toHaveURL(new RegExp(`${escapeRegExp(lp(jobPath(job)))}$`));
    await expect(page.getByRole("heading", { level: 1, name: title })).toBeVisible();
    await expect(page.getByText("Mô tả công việc", { exact: false }).first()).toBeVisible();
    await expect(page.getByText("Liên hệ", { exact: true })).toBeVisible();

    const canonical = await page.locator('link[rel="canonical"]').getAttribute("href");
    expect(canonical).toContain(jobPath(job));

    const jsonLd = await page.locator('script[type="application/ld+json"]').allTextContents();
    expect(jsonLd.join(" ")).toContain('"JobPosting"');
    expect(jsonLd.join(" ")).toContain('"validThrough"');
  });

  test("dedicated /jobs route lists jobs and keeps pagination base path", async ({ page }) => {
    await page.goto(lp("/jobs"));
    await expect(page.getByRole("heading", { level: 1, name: "Việc làm IT remote" })).toBeVisible();
    await expect(page.locator('link[rel="canonical"]')).toHaveAttribute("href", /\/vi\/jobs$/);
  });

  test("legacy /jobs/{id} URL still resolves", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const title = `E2E Legacy Job ${uniqueSuffix()}`;
    const job = await seedApprovedJobOnly(request, title);

    await page.goto(lp(`/jobs/${job.id}`));
    await expect(page.getByRole("heading", { level: 1, name: title })).toBeVisible();
    await expect(page.getByText("URL cũ dạng", { exact: false })).toBeVisible();
  });

  test("sitemap and robots are served", async ({ request }) => {
    const sitemap = await request.get("/sitemap.xml");
    expect(sitemap.ok()).toBeTruthy();
    expect(await sitemap.text()).toContain("<urlset");

    const robots = await request.get("/robots.txt");
    expect(robots.ok()).toBeTruthy();
    expect(await robots.text()).toContain(`Disallow: /${E2E_LOCALE}/admin`);
  });
});
