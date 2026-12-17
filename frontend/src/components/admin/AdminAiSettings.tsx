"use client";

import { useEffect, useMemo, useState, type FormEvent } from "react";
import { useLocale, useTranslations } from "next-intl";

import { Button } from "@/components/ui/Button";
import { Icon } from "@/components/ui/Icon";
import { Input } from "@/components/ui/Input";
import {
  CHAT_PROVIDERS,
  CHAT_PROVIDER_PRESETS,
  chatSettingsSignature,
  requiresApiKey,
} from "@/lib/aiSettings";
import { getApiErrorMessage } from "@/lib/errors";
import {
  getChatSettings,
  resetChatSettings,
  saveChatSettings,
  testChatSettings,
} from "@/services/chatSettings";
import type { ChatProvider, ChatSettingsResponse } from "@/types";

type FormState = {
  provider: ChatProvider;
  baseUrl: string;
  model: string;
  apiKey: string;
  enabled: boolean;
  toolCallingEnabled: boolean;
};

type TestState =
  | { status: "idle" }
  | { status: "testing"; signature: string }
  | { status: "success"; signature: string; latencyMs: number }
  | { status: "error"; signature: string; message: string };

export function AdminAiSettings() {
  const t = useTranslations("aiSettings");
  const e = useTranslations("errors");
  const locale = useLocale();

  const [settings, setSettings] = useState<ChatSettingsResponse | null>(null);
  const [form, setForm] = useState<FormState | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [testState, setTestState] = useState<TestState>({ status: "idle" });
  const [saving, setSaving] = useState(false);
  const [resetting, setResetting] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [flash, setFlash] = useState<"saved" | "reset" | null>(null);

  function applySettings(data: ChatSettingsResponse) {
    setSettings(data);
    setForm({
      provider: data.provider,
      baseUrl: data.base_url,
      model: data.model,
      apiKey: "",
      enabled: data.enabled,
      toolCallingEnabled: data.tool_calling_enabled ?? true,
    });
    setTestState({ status: "idle" });
    setSaveError(null);
  }

  async function loadSettings() {
    setLoading(true);
    setLoadError(null);
    try {
      applySettings(await getChatSettings());
    } catch (caught) {
      setLoadError(getApiErrorMessage(e, caught));
    } finally {
      setLoading(false);
    }
  }

  useEffect(() => {
    void loadSettings();
    // Chỉ tải 1 lần khi mount; retry dùng nút Riêng.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const signature = useMemo(() => (form ? chatSettingsSignature(form) : ""), [form]);

  if (loading) {
    return (
      <div className="mx-auto max-w-[960px] px-6 py-8 text-body-md text-secondary">
        {t("loading")}
      </div>
    );
  }

  if (loadError || !form) {
    return (
      <div className="mx-auto max-w-[960px] px-6 py-8">
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-error/30 bg-error-container px-4 py-3 text-body-sm text-on-error-container"
        >
          <span>{loadError ?? t("loadError")}</span>
          <Button type="button" variant="outline" onClick={() => void loadSettings()}>
            {t("retry")}
          </Button>
        </div>
      </div>
    );
  }

  const needsKey = requiresApiKey(form.provider);
  const savedSameProvider =
    settings?.provider === form.provider && settings?.api_key_configured === true;
  const hasKey = form.apiKey.trim() !== "" || savedSameProvider;
  const canTest =
    testState.status !== "testing"
    && !saving
    && !resetting
    && form.baseUrl.trim() !== ""
    && form.model.trim() !== ""
    && (!needsKey || hasKey);
  const canSave =
    testState.status === "success"
    && testState.signature === signature
    && !saving
    && !resetting;
  const testSuccess =
    testState.status === "success" && testState.signature === signature ? testState : null;
  const testError =
    testState.status === "error" && testState.signature === signature ? testState.message : null;

  const keyPlaceholder =
    savedSameProvider && settings?.api_key_masked
      ? t("apiKeyKeepPlaceholder", { masked: settings.api_key_masked })
      : needsKey
        ? t("apiKeyRequiredPlaceholder")
        : t("apiKeyOptionalPlaceholder");

  function updateForm(patch: Partial<FormState>) {
    setForm((current) => (current ? { ...current, ...patch } : current));
    setTestState({ status: "idle" });
    setSaveError(null);
    setFlash(null);
  }

  function selectProvider(provider: ChatProvider) {
    if (!form || form.provider === provider) {
      return;
    }
    const preset = CHAT_PROVIDER_PRESETS[provider];
    const baseUrl =
      provider === "ollama" && settings?.provider === "ollama"
        ? settings.base_url
        : preset.baseUrl;
    setForm({
      ...form,
      provider,
      baseUrl,
      model: preset.model,
      apiKey: "",
    });
    setTestState({ status: "idle" });
    setSaveError(null);
    setFlash(null);
  }

  async function handleTest() {
    if (!form || !canTest) {
      return;
    }
    const currentSignature = chatSettingsSignature(form);
    setTestState({ status: "testing", signature: currentSignature });
    setSaveError(null);
    setFlash(null);
    try {
      const response = await testChatSettings({
        provider: form.provider,
        base_url: form.baseUrl.trim(),
        model: form.model.trim(),
        api_key: form.apiKey.trim() || undefined,
      });
      setTestState({
        status: "success",
        signature: currentSignature,
        latencyMs: response.latency_ms,
      });
    } catch (caught) {
      setTestState({
        status: "error",
        signature: currentSignature,
        message: getApiErrorMessage(e, caught),
      });
    }
  }

  async function handleSave(event?: FormEvent) {
    event?.preventDefault();
    if (!form || !canSave) {
      return;
    }
    setSaving(true);
    setSaveError(null);
    setFlash(null);
    try {
      const data = await saveChatSettings({
        provider: form.provider,
        base_url: form.baseUrl.trim(),
        model: form.model.trim(),
        api_key: form.apiKey.trim() || undefined,
        enabled: form.enabled,
        tool_calling_enabled: form.toolCallingEnabled,
      });
      applySettings(data);
      setFlash("saved");
    } catch (caught) {
      setSaveError(getApiErrorMessage(e, caught));
    } finally {
      setSaving(false);
    }
  }

  async function handleReset() {
    if (!settings || settings.source !== "db" || resetting || saving) {
      return;
    }
    if (!window.confirm(t("resetConfirm"))) {
      return;
    }
    setResetting(true);
    setSaveError(null);
    setFlash(null);
    try {
      const data = await resetChatSettings();
      applySettings(data);
      setFlash("reset");
    } catch (caught) {
      setSaveError(getApiErrorMessage(e, caught));
    } finally {
      setResetting(false);
    }
  }

  function formatUpdatedAt(value: string | null): string {
    if (!value) {
      return t("never");
    }
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) {
      return value;
    }
    return date.toLocaleString(locale === "vi" ? "vi-VN" : "en-US");
  }

  const inputClass = "mt-1";

  return (
    <div className="mx-auto max-w-[960px]">
      <header className="mb-6">
        <h1 className="font-display text-headline-lg text-on-surface">{t("title")}</h1>
        <p className="mt-1 text-body-md text-on-surface-variant">{t("subtitle")}</p>
      </header>

      {settings ? (
        <section
          aria-label={t("currentStatus")}
          className="mb-6 rounded-xl border border-outline-variant bg-surface-container-lowest p-6 shadow-sm"
        >
          <div className="mb-4 flex flex-wrap items-center gap-2">
            <Icon name="smart_toy" className="text-primary" />
            <h2 className="font-display text-headline-sm text-on-surface">{t("currentStatus")}</h2>
            <span className="rounded-full bg-surface-container px-3 py-1 text-label-sm text-secondary">
              {t(`sources.${settings.source}`)}
            </span>
          </div>
          <dl className="grid grid-cols-1 gap-x-6 gap-y-3 sm:grid-cols-2">
            <div>
              <dt className="text-label-sm text-secondary">{t("provider")}</dt>
              <dd className="text-body-md text-on-surface">
                {t(`providers.${settings.provider}.name`)}
              </dd>
            </div>
            <div>
              <dt className="text-label-sm text-secondary">{t("statusModel")}</dt>
              <dd className="text-body-md text-on-surface">{settings.model}</dd>
            </div>
            <div className="sm:col-span-2">
              <dt className="text-label-sm text-secondary">{t("baseUrl")}</dt>
              <dd className="break-all text-body-md text-on-surface">{settings.base_url}</dd>
            </div>
            <div>
              <dt className="text-label-sm text-secondary">{t("statusKey")}</dt>
              <dd className="text-body-md text-on-surface">
                {settings.api_key_configured
                  ? t("keyConfiguredMasked", { masked: settings.api_key_masked ?? "••••" })
                  : t("keyNotConfigured")}
              </dd>
            </div>
            <div>
              <dt className="text-label-sm text-secondary">{t("statusEnabled")}</dt>
              <dd className="text-body-md text-on-surface">
                {settings.enabled ? t("statusOn") : t("statusOff")}
              </dd>
            </div>
            <div>
              <dt className="text-label-sm text-secondary">{t("statusToolCalling")}</dt>
              <dd className="text-body-md text-on-surface">
                {settings.tool_calling_enabled ? t("toolCallingOn") : t("toolCallingOff")}
              </dd>
            </div>
            <div>
              <dt className="text-label-sm text-secondary">{t("statusUpdated")}</dt>
              <dd className="text-body-md text-on-surface">{formatUpdatedAt(settings.updated_at)}</dd>
            </div>
          </dl>
        </section>
      ) : null}

      <form onSubmit={(event) => void handleSave(event)} className="space-y-6">
        <section className="rounded-xl border border-outline-variant bg-surface-container-lowest p-6 shadow-sm">
          <h2 className="mb-4 font-display text-headline-sm text-on-surface">{t("provider")}</h2>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
            {CHAT_PROVIDERS.map((provider) => {
              const selected = form.provider === provider;
              return (
                <button
                  key={provider}
                  type="button"
                  aria-label={t(`providers.${provider}.name`)}
                  aria-pressed={selected}
                  onClick={() => selectProvider(provider)}
                  className={`rounded-xl border p-4 text-left transition-colors ${
                    selected
                      ? "border-primary bg-primary-container text-on-primary-container"
                      : "border-outline-variant bg-surface-container-lowest text-on-surface hover:bg-surface-container"
                  }`}
                >
                  <span className="block text-label-md font-medium">
                    {t(`providers.${provider}.name`)}
                  </span>
                  <span className="mt-1 block text-body-sm opacity-80">
                    {t(`providers.${provider}.description`)}
                  </span>
                </button>
              );
            })}
          </div>
        </section>

        <section className="rounded-xl border border-outline-variant bg-surface-container-lowest p-6 shadow-sm">
          <h2 className="mb-4 font-display text-headline-sm text-on-surface">{t("connection")}</h2>
          <div className="space-y-4">
            <div>
              <label htmlFor="ai-base-url" className="mb-1 block text-label-sm text-secondary">
                {t("baseUrl")} *
              </label>
              <Input
                id="ai-base-url"
                name="base_url"
                type="url"
                value={form.baseUrl}
                onChange={(event) => updateForm({ baseUrl: event.target.value })}
                placeholder={t("baseUrlPlaceholder")}
                className={inputClass}
              />
              {form.provider === "ollama" ? (
                <p className="mt-1 text-body-sm text-secondary">{t("baseUrlHintOllama")}</p>
              ) : null}
            </div>

            <div>
              <label htmlFor="ai-model" className="mb-1 block text-label-sm text-secondary">
                {t("model")} *
              </label>
              <Input
                id="ai-model"
                name="model"
                value={form.model}
                onChange={(event) => updateForm({ model: event.target.value })}
                placeholder={t("modelPlaceholder")}
                className={inputClass}
              />
            </div>

            <div>
              <label htmlFor="ai-api-key" className="mb-1 block text-label-sm text-secondary">
                {t("apiKey")}
              </label>
              <Input
                id="ai-api-key"
                name="api_key"
                type="password"
                autoComplete="new-password"
                value={form.apiKey}
                onChange={(event) => updateForm({ apiKey: event.target.value })}
                placeholder={keyPlaceholder}
                className={inputClass}
              />
              <p className="mt-1 text-body-sm text-secondary">{t("apiKeyHint")}</p>
              {needsKey && !hasKey ? (
                <p className="mt-1 text-body-sm text-error">{t("keyMissing")}</p>
              ) : null}
            </div>

            <label className="flex items-start gap-3 rounded-lg border border-outline-variant bg-surface p-3">
              <input
                id="ai-enabled"
                name="enabled"
                type="checkbox"
                checked={form.enabled}
                onChange={(event) => updateForm({ enabled: event.target.checked })}
                className="mt-1 h-4 w-4 accent-[var(--color-primary)]"
              />
              <span>
                <span className="block text-label-md text-on-surface">{t("enabled")}</span>
                <span className="block text-body-sm text-secondary">{t("enabledHint")}</span>
              </span>
            </label>
            <label className="flex items-start gap-3 rounded-lg border border-outline-variant bg-surface p-3">
              <input
                id="ai-tool-calling"
                name="tool_calling_enabled"
                type="checkbox"
                checked={form.toolCallingEnabled}
                onChange={(event) => {
                  const checked = event.target.checked;
                  setForm((current) => (current ? { ...current, toolCallingEnabled: checked } : current));
                  setSaveError(null);
                  setFlash(null);
                }}
                className="mt-1 h-4 w-4 accent-[var(--color-primary)]"
              />
              <span>
                <span className="block text-label-md text-on-surface">{t("toolCalling")}</span>
                <span className="block text-body-sm text-secondary">{t("toolCallingHint")}</span>
              </span>
            </label>
          </div>
        </section>

        <section className="rounded-xl border border-outline-variant bg-surface-container-lowest p-6 shadow-sm">
          <div className="flex flex-wrap items-center gap-3">
            <Button
              type="button"
              variant="outline"
              onClick={() => void handleTest()}
              disabled={!canTest}
            >
              <Icon name="wifi_tethering" className="text-[18px]" />
              {testState.status === "testing" ? t("testing") : t("testConnection")}
            </Button>
            <Button type="submit" variant="primary" disabled={!canSave}>
              <Icon name="save" className="text-[18px]" />
              {saving ? t("saving") : t("save")}
            </Button>
            {settings?.source === "db" ? (
              <Button
                type="button"
                variant="ghost"
                onClick={() => void handleReset()}
                disabled={resetting || saving}
              >
                <Icon name="restart_alt" className="text-[18px]" />
                {resetting ? t("resetting") : t("resetEnv")}
              </Button>
            ) : null}
          </div>
          <p className="mt-3 text-body-sm text-secondary">{t("testRequiredHint")}</p>

          {testState.status === "testing" ? (
            <div
              role="status"
              className="mt-4 flex items-center gap-2 rounded-lg border border-outline-variant bg-surface px-4 py-2 text-body-sm text-secondary"
            >
              <Icon name="hourglass_empty" className="text-[18px]" />
              {t("testing")}
            </div>
          ) : null}
          {testSuccess ? (
            <div
              role="status"
              className="mt-4 flex items-start gap-2 rounded-lg border border-primary/30 bg-primary-fixed/40 px-4 py-2 text-body-sm text-on-surface"
            >
              <Icon name="check_circle" className="text-[18px] text-primary" />
              <span>{t("testSuccess", { latency: testSuccess.latencyMs })}</span>
            </div>
          ) : null}
          {testError ? (
            <div
              role="alert"
              className="mt-4 flex items-start gap-2 rounded-lg border border-error/30 bg-error-container px-4 py-2 text-body-sm text-on-error-container"
            >
              <Icon name="error" className="text-[18px]" />
              <span>{testError}</span>
            </div>
          ) : null}
          {saveError ? (
            <div
              role="alert"
              className="mt-4 flex items-start gap-2 rounded-lg border border-error/30 bg-error-container px-4 py-2 text-body-sm text-on-error-container"
            >
              <Icon name="error" className="text-[18px]" />
              <span>{saveError}</span>
            </div>
          ) : null}
          {flash ? (
            <div
              role="status"
              className="mt-4 flex items-start gap-2 rounded-lg border border-primary/30 bg-primary-fixed/40 px-4 py-2 text-body-sm text-on-surface"
            >
              <Icon name="check_circle" className="text-[18px] text-primary" />
              <span>{t(flash === "saved" ? "saved" : "resetDone")}</span>
            </div>
          ) : null}
        </section>
      </form>
    </div>
  );
}
