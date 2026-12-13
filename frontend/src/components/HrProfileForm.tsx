"use client";

import { useState } from "react";
import { useTranslations } from "next-intl";

import { useRouter } from "@/i18n/navigation";
import { ApiError, updateHrProfile } from "@/lib/api";
import type { HrProfile } from "@/types/api";

const CHANNELS = ["email", "phone", "zalo", "telegram", "linkedin"] as const;

type ContactRow = { channel: string; value: string };

export function HrProfileForm({ profile }: { profile: HrProfile }) {
  const t = useTranslations("profile");
  const router = useRouter();
  const [name, setName] = useState(profile.name);
  const [company, setCompany] = useState(profile.company_name ?? "");
  const [avatar, setAvatar] = useState(profile.avatar ?? "");
  const [contacts, setContacts] = useState<ContactRow[]>(
    profile.contacts.map((contact) => ({ channel: contact.channel, value: contact.value })),
  );
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [pending, setPending] = useState(false);

  function updateContact(index: number, patch: Partial<ContactRow>) {
    setContacts((current) =>
      current.map((contact, i) => (i === index ? { ...contact, ...patch } : contact)),
    );
    setSaved(false);
  }

  function addContact() {
    const unused = CHANNELS.find((channel) => !contacts.some((c) => c.channel === channel));
    setContacts((current) => [...current, { channel: unused ?? "email", value: "" }]);
    setSaved(false);
  }

  function removeContact(index: number) {
    setContacts((current) => current.filter((_, i) => i !== index));
    setSaved(false);
  }

  async function onSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPending(true);
    setError(null);
    setSaved(false);

    const filled = contacts.filter((contact) => contact.value.trim() !== "");
    const channels = new Set<string>();
    for (const contact of filled) {
      if (channels.has(contact.channel)) {
        setError(t("duplicateChannel"));
        setPending(false);
        return;
      }
      channels.add(contact.channel);
    }

    try {
      await updateHrProfile({
        name: name.trim(),
        company_name: company.trim(),
        avatar: avatar.trim(),
        contacts: filled.map((contact) => ({
          channel: contact.channel,
          value: contact.value.trim(),
        })),
      });
      setSaved(true);
      router.refresh();
    } catch (caught) {
      if (caught instanceof ApiError) {
        setError(
          caught.details.length > 0
            ? caught.details.map((detail) => `${detail.field}: ${detail.reason}`).join("; ")
            : caught.message,
        );
      } else {
        setError(t("saveFailed"));
      }
    } finally {
      setPending(false);
    }
  }

  return (
    <form onSubmit={onSubmit} className="space-y-5">
      <div className="grid gap-4 sm:grid-cols-2">
        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("name")}</span>
          <input
            id="name"
            name="name"
            required
            maxLength={100}
            value={name}
            onChange={(event) => {
              setName(event.target.value);
              setSaved(false);
            }}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">{t("company")}</span>
          <input
            id="company_name"
            name="company_name"
            maxLength={150}
            value={company}
            onChange={(event) => {
              setCompany(event.target.value);
              setSaved(false);
            }}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm sm:col-span-2">
          <span className="text-slate-600">{t("avatar")}</span>
          <input
            id="avatar"
            name="avatar"
            type="url"
            maxLength={255}
            value={avatar}
            onChange={(event) => {
              setAvatar(event.target.value);
              setSaved(false);
            }}
            placeholder="https://..."
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
          <span className="text-xs text-slate-500">{t("avatarHint")}</span>
        </label>
      </div>

      <section className="space-y-3 rounded-xl border border-slate-200 bg-white p-4">
        <div>
          <h2 className="font-medium text-slate-900">{t("contacts")}</h2>
          <p className="mt-1 text-xs text-slate-500">{t("contactHint")}</p>
        </div>

        {contacts.length === 0 ? (
          <p className="text-sm text-slate-500">{t("noContacts")}</p>
        ) : null}

        <div className="space-y-2">
          {contacts.map((contact, index) => (
            <div key={index} className="flex flex-wrap items-end gap-2">
              <label className="flex flex-col gap-1 text-xs">
                <span className="text-slate-500">{t("channel")}</span>
                <select
                  id={`contact-channel-${index}`}
                  value={contact.channel}
                  onChange={(event) => updateContact(index, { channel: event.target.value })}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                >
                  {CHANNELS.map((channel) => (
                    <option key={channel} value={channel}>
                      {t(`channels.${channel}`)}
                    </option>
                  ))}
                </select>
              </label>
              <label className="flex min-w-64 flex-1 flex-col gap-1 text-xs">
                <span className="text-slate-500">{t("value")}</span>
                <input
                  id={`contact-value-${index}`}
                  value={contact.value}
                  maxLength={255}
                  onChange={(event) => updateContact(index, { value: event.target.value })}
                  className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
                />
              </label>
              <button
                type="button"
                onClick={() => removeContact(index)}
                className="rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-700 hover:bg-slate-50"
              >
                {t("remove")}
              </button>
            </div>
          ))}
        </div>

        <button
          type="button"
          onClick={addContact}
          className="rounded-lg border border-blue-300 px-3 py-2 text-sm font-medium text-blue-700 hover:bg-blue-50"
        >
          {t("addContact")}
        </button>
      </section>

      {error ? (
        <p className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}

      {saved ? (
        <p className="rounded-lg border border-green-200 bg-green-50 px-3 py-2 text-sm text-green-800">
          {t("saved")}
        </p>
      ) : null}

      <div className="flex items-center gap-3">
        <button
          type="submit"
          disabled={pending}
          className="rounded-lg bg-blue-600 px-5 py-2 font-medium text-white hover:bg-blue-700 disabled:opacity-60"
        >
          {pending ? t("saving") : t("save")}
        </button>
        <p className="text-xs text-slate-500">{t("note")}</p>
      </div>
    </form>
  );
}
