import { describe, expect, it } from "vitest";

import {
  CHAT_PROVIDER_PRESETS,
  CHAT_PROVIDERS,
  chatSettingsSignature,
  requiresApiKey,
} from "./aiSettings";

describe("aiSettings helpers", () => {
  it("exposes providers and presets", () => {
    expect(CHAT_PROVIDERS).toEqual(["ollama", "openai", "deepseek", "gemini", "custom"]);
    expect(CHAT_PROVIDER_PRESETS.openai.baseUrl).toBe("https://api.openai.com/v1");
    expect(CHAT_PROVIDER_PRESETS.deepseek.baseUrl).toBe("https://api.deepseek.com/v1");
    expect(CHAT_PROVIDER_PRESETS.gemini.baseUrl).toContain("generativelanguage.googleapis.com");
  });

  it("requires api key only for hosted providers", () => {
    expect(requiresApiKey("ollama")).toBe(false);
    expect(requiresApiKey("custom")).toBe(false);
    expect(requiresApiKey("openai")).toBe(true);
    expect(requiresApiKey("deepseek")).toBe(true);
    expect(requiresApiKey("gemini")).toBe(true);
  });

  it("builds a stable signature ignoring surrounding whitespace", () => {
    const base = {
      provider: "openai" as const,
      baseUrl: " https://api.openai.com/v1 ",
      model: " gpt-4o-mini ",
      apiKey: " sk-test ",
    };
    expect(chatSettingsSignature(base)).toBe(
      chatSettingsSignature({
        provider: "openai",
        baseUrl: "https://api.openai.com/v1",
        model: "gpt-4o-mini",
        apiKey: "sk-test",
      }),
    );
    expect(chatSettingsSignature({ ...base, model: "gpt-4o" })).not.toBe(
      chatSettingsSignature(base),
    );
    expect(chatSettingsSignature({ ...base, provider: "deepseek" })).not.toBe(
      chatSettingsSignature(base),
    );
  });
});
