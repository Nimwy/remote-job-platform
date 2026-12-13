import { describe, expect, it } from "vitest";

import { contactHref, formatSalary } from "./format";

describe("formatSalary", () => {
  it("returns negotiable when both bounds are missing", () => {
    expect(formatSalary(null, null, null)).toBe("Thương lượng");
  });

  it("formats a range", () => {
    const value = formatSalary(1000, 2000, "USD");
    expect(value).toContain("1.000");
    expect(value).toContain("2.000");
    expect(value).toContain("USD");
  });

  it("formats single bounds", () => {
    expect(formatSalary(1000, null, "USD")).toContain("Từ");
    expect(formatSalary(null, 2000, "USD")).toContain("Tới");
  });
});

describe("contactHref", () => {
  it("builds mail, phone and telegram links", () => {
    expect(contactHref("email", "hr@example.com")).toBe("mailto:hr@example.com");
    expect(contactHref("phone", "0901234567")).toBe("tel:0901234567");
    expect(contactHref("telegram", "@hr")).toBe("https://t.me/hr");
    expect(contactHref("telegram", "hr")).toBe("https://t.me/hr");
  });

  it("returns null for channels without a direct link", () => {
    expect(contactHref("zalo", "0901234567")).toBeNull();
    expect(contactHref("linkedin", "hr")).toBeNull();
  });
});
