import { describe, expect, it } from "vitest";

import { jobCanonicalPath, jobPath, parseJobId } from "./jobUrl";

describe("jobPath", () => {
  it("uses slug and id", () => {
    expect(jobPath({ id: 12, slug: "react-developer" })).toBe("/jobs/react-developer-12");
  });

  it("falls back to job when slug is empty", () => {
    expect(jobPath({ id: 3, slug: null })).toBe("/jobs/job-3");
    expect(jobPath({ id: 3, slug: "   " })).toBe("/jobs/job-3");
  });

  it("canonical path equals job path", () => {
    const job = { id: 7, slug: "backend" };
    expect(jobCanonicalPath(job)).toBe(jobPath(job));
  });
});

describe("parseJobId", () => {
  it("parses slug and legacy id URLs", () => {
    expect(parseJobId("react-developer-12")).toBe(12);
    expect(parseJobId("12")).toBe(12);
    expect(parseJobId("job-1")).toBe(1);
  });

  it("rejects invalid values", () => {
    expect(parseJobId("react-developer")).toBeNull();
    expect(parseJobId("job-0")).toBeNull();
    expect(parseJobId("job-12abc")).toBeNull();
    expect(parseJobId("")).toBeNull();
  });
});
