import { expect, test } from "@playwright/test";

import {
  ADMIN_EMAIL,
  ADMIN_PASSWORD,
  loginApi,
  seedApprovedJob,
  uniqueSuffix,
} from "./helpers";

type JsonLdBlock = Record<string, unknown>;

test.describe("Company jobs page", () => {
  test.skip(!ADMIN_EMAIL || !ADMIN_PASSWORD, "Cần E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD");

  test("lists jobs by company and links from job card and job detail", async ({ page, request }) => {
    await loginApi(request, ADMIN_EMAIL, ADMIN_PASSWORD);
    const suffix = uniqueSuffix();
    const company = `E2E Alpha ${suffix}`;
    const companySlug = `e2e-alpha-${suffix}`;
    const otherCompany = `E2E Beta ${suffix}`;
    const otherSlug = `e2e-beta-${suffix}`;

    const titleA = `Company Job A ${suffix}`;
    const titleB = `Company Job B ${suffix}`;
    const otherTitle = `Other Company Job ${suffix}`;
    const jobA = await seedApprovedJob(request, titleA, { company });
    await seedApprovedJob(request, titleB, { company });
    await seedApprovedJob(request, otherTitle, { company: otherCompany });

    await page.goto("/vi");
    const companyLink = page.getByRole("link", { name: company, exact: true }).first();
    await expect(companyLink).toBeVisible();
    await companyLink.click();
    await expect(page).toHaveURL(new RegExp(`/vi/company/${companySlug}$`));
    await expect(page.getByRole("heading", { level: 1, name: `Việc làm tại ${company}` })).toBeVisible();
    await expect(page.getByText(titleA).first()).toBeVisible();
    await expect(page.getByText(titleB).first()).toBeVisible();
    await expect(page.getByText(otherTitle)).toHaveCount(0);

    const blocks = await page.locator('script[type="application/ld+json"]').allTextContents();
    const jsonLd = blocks.map((block) => JSON.parse(block) as JsonLdBlock);
    expect(jsonLd.some((block) => block["@type"] === "CollectionPage")).toBe(true);
    expect(jsonLd.some((block) => block["@type"] === "BreadcrumbList")).toBe(true);

    await page.goto(`/vi/jobs/${jobA.slug}-${jobA.id}`);
    await expect(page.getByRole("heading", { level: 1, name: titleA })).toBeVisible();
    await page.getByRole("link", { name: company, exact: true }).click();
    await expect(page).toHaveURL(new RegExp(`/vi/company/${companySlug}$`));
    await expect(page.getByText(titleA).first()).toBeVisible();

    const otherResponse = await page.goto(`/vi/company/${otherSlug}`);
    expect(otherResponse?.status()).toBe(200);
    await expect(page.getByRole("heading", { level: 1, name: `Việc làm tại ${otherCompany}` })).toBeVisible();
    await expect(page.getByText(otherTitle).first()).toBeVisible();
    await expect(page.getByText(titleA)).toHaveCount(0);

    const missing = await page.goto("/vi/company/khong-ton-tai");
    expect(missing?.status()).toBe(404);
  });
});
