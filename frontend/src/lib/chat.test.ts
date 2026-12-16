import { describe, expect, it } from "vitest";

import {
  CHAT_MAX_HISTORY,
  isChatHiddenPath,
  parseStoredMessages,
  toHistoryPayload,
  trimMessages,
  type ChatMessageItem,
} from "./chat";

function messages(count: number): ChatMessageItem[] {
  return Array.from({ length: count }, (_, index) => ({
    id: `m-${index}`,
    role: index % 2 === 0 ? "user" : "assistant",
    content: `message ${index}`,
  }));
}

describe("chat persistence helpers", () => {
  it("keeps only the last 9 messages", () => {
    const trimmed = trimMessages(messages(12));
    expect(trimmed).toHaveLength(CHAT_MAX_HISTORY);
    expect(trimmed[0].content).toBe("message 3");
    expect(trimmed[trimmed.length - 1].content).toBe("message 11");
  });

  it("parses valid history and drops invalid entries", () => {
    const parsed = parseStoredMessages(
      JSON.stringify([
        { id: "a", role: "user", content: "hello" },
        { id: "b", role: "system", content: "ignore" },
        { id: "c", role: "assistant", content: "" },
        { role: "assistant", content: "hi", citations: [{ id: 1, title: "Job", url: "/jobs/job-1" }] },
      ]),
    );
    expect(parsed).toHaveLength(2);
    expect(parsed[0].content).toBe("hello");
    expect(parsed[1].citations).toEqual([{ id: 1, title: "Job", url: "/jobs/job-1" }]);
  });

  it("returns empty for corrupt storage", () => {
    expect(parseStoredMessages("{not-json")).toEqual([]);
    expect(parseStoredMessages(null)).toEqual([]);
  });

  it("builds history payload capped at 9 messages without citations", () => {
    const payload = toHistoryPayload(messages(11));
    expect(payload).toHaveLength(9);
    expect(payload[0]).toEqual({ role: "user", content: "message 2" });
    expect(payload[0]).not.toHaveProperty("id");
    expect(payload[0]).not.toHaveProperty("citations");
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
