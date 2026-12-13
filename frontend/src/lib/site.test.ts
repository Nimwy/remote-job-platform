import { describe, expect, it } from "vitest";

import { absoluteUrl, localeAlternates, SITE_URL } from "./site";

describe("absoluteUrl", () => {
  it("keeps absolute URLs untouched", () => {
    expect(absoluteUrl("https://example.com/jobs")).toBe("https://example.com/jobs");
  });

  it("adds locale prefix", () => {
    expect(absoluteUrl("/", "vi")).toBe(`${SITE_URL}/vi`);
    expect(absoluteUrl("jobs/react-1", "en")).toBe(`${SITE_URL}/en/jobs/react-1`);
  });

  it("works without locale for legacy callers", () => {
    expect(absoluteUrl("/jobs/1")).toBe(`${SITE_URL}/jobs/1`);
  });
});

describe("localeAlternates", () => {
  it("returns canonical and both hreflang URLs", () => {
    expect(localeAlternates("vi", "/login")).toEqual({
      canonical: `${SITE_URL}/vi/login`,
      languages: {
        vi: `${SITE_URL}/vi/login`,
        en: `${SITE_URL}/en/login`,
      },
    });
  });
});
