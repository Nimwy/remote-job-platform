import { describe, expect, it } from "vitest";

import type { ChatHistoryMessage } from "@/types";

import { isChatHiddenPath, mapHistoryMessages } from "./chat";

describe("chat helpers", () => {
  it("maps stored history messages from DB into UI items", () => {
    const stored: ChatHistoryMessage[] = [
      { role: "user", content: "Tìm Java" },
      {
        role: "assistant",
        content: "Có job Java",
        citations: [{ id: 1, title: "Java Developer", url: "/jobs/java-developer-1" }],
        created_at: "2026-12-18T03:00:00Z",
      },
    ];
    const items = mapHistoryMessages(stored);
    expect(items).toHaveLength(2);
    expect(items[0]).toMatchObject({ role: "user", content: "Tìm Java" });
    expect(items[0].citations).toBeUndefined();
    expect(items[1]).toMatchObject({ role: "assistant", content: "Có job Java" });
    expect(items[1].citations).toEqual([
      { id: 1, title: "Java Developer", url: "/jobs/java-developer-1" },
    ]);
    expect(items[0].id).toBeTruthy();
    expect(items[1].id).toBeTruthy();
    expect(items[0].id).not.toBe(items[1].id);
  });

  it("drops invalid history entries and citations", () => {
    const stored = [
      { role: "user", content: "hello" },
      { role: "system", content: "ignore" },
      { role: "assistant", content: "" },
      {
        role: "assistant",
        content: "hi",
        citations: [
          { id: 1, title: "Job", url: "/jobs/job-1" },
          { id: "bad", title: "Bad", url: "/jobs/bad" },
          null,
        ],
      },
    ] as unknown as ChatHistoryMessage[];
    const items = mapHistoryMessages(stored);
    expect(items).toHaveLength(2);
    expect(items[0].content).toBe("hello");
    expect(items[1].citations).toEqual([{ id: 1, title: "Job", url: "/jobs/job-1" }]);
  });

  it("returns empty for missing or invalid history payload", () => {
    expect(mapHistoryMessages(undefined)).toEqual([]);
    expect(mapHistoryMessages(null)).toEqual([]);
  });

  it("hides on private and auth routes", () => {
    expect(isChatHiddenPath("/login")).toBe(true);
    expect(isChatHiddenPath("/register")).toBe(true);
    expect(isChatHiddenPath("/hr")).toBe(true);
    expect(isChatHiddenPath("/hr/jobs/new")).toBe(true);
    expect(isChatHiddenPath("/admin")).toBe(true);
    expect(isChatHiddenPath("/admin/jobs")).toBe(true);
    expect(isChatHiddenPath("/")).toBe(false);
    expect(isChatHiddenPath("/jobs/java-developer-1")).toBe(false);
    expect(isChatHiddenPath("/category/backend")).toBe(false);
  });
});
