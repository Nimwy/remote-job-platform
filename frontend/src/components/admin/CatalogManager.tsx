"use client";

import { useState } from "react";
import { useTranslations } from "next-intl";

import { useRouter } from "@/i18n/navigation";

import {
  ApiError,
  createCategory,
  createTag,
  deactivateCategory,
  deactivateTag,
  updateCategory,
  updateTag,
} from "@/lib/api";
import type { CatalogCategory, Tag } from "@/types/api";

export function CatalogManager({
  categories,
  tags,
}: {
  categories: CatalogCategory[];
  tags: Tag[];
}) {
  const t = useTranslations("catalog");
  const router = useRouter();
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [newCategory, setNewCategory] = useState({ name: "", slug: "", sort_order: "0" });
  const [newTag, setNewTag] = useState({ name: "", slug: "" });
  const [editing, setEditing] = useState<{ type: "category" | "tag"; id: number; name: string; slug: string } | null>(null);

  async function run(action: () => Promise<unknown>, reset?: () => void) {
    setBusy(true);
    setError(null);
    try {
      await action();
      reset?.();
      setEditing(null);
      router.refresh();
    } catch (caught) {
      if (caught instanceof ApiError) {
        setError(
          caught.details.length > 0
            ? caught.details.map((detail) => `${detail.field}: ${detail.reason}`).join("; ")
            : caught.message,
        );
      } else {
        setError(t("actionFailed"));
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-6">
      {error ? (
        <p className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
          {error}
        </p>
      ) : null}

      <section className="rounded-xl border border-slate-200 bg-white">
        <header className="border-b border-slate-100 px-4 py-3">
          <h2 className="font-semibold text-slate-900">{t("categoryTitle")}</h2>
          <p className="mt-1 text-xs text-slate-500">{t("categoryHint")}</p>
        </header>

        <div className="flex flex-wrap items-end gap-2 border-b border-slate-100 px-4 py-3">
          <label className="flex flex-col gap-1 text-xs">
            <span className="text-slate-500">{t("name")}</span>
            <input
              value={newCategory.name}
              onChange={(event) => setNewCategory((c) => ({ ...c, name: event.target.value }))}
              className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </label>
          <label className="flex flex-col gap-1 text-xs">
            <span className="text-slate-500">{t("slug")}</span>
            <input
              value={newCategory.slug}
              onChange={(event) => setNewCategory((c) => ({ ...c, slug: event.target.value }))}
              className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </label>
          <label className="flex flex-col gap-1 text-xs">
            <span className="text-slate-500">{t("sortOrder")}</span>
            <input
              type="number"
              min={0}
              value={newCategory.sort_order}
              onChange={(event) => setNewCategory((c) => ({ ...c, sort_order: event.target.value }))}
              className="w-24 rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </label>
          <button
            type="button"
            disabled={busy || newCategory.name.trim() === ""}
            onClick={() =>
              run(
                () =>
                  createCategory({
                    name: newCategory.name.trim(),
                    slug: newCategory.slug.trim() || null,
                    sort_order: Number(newCategory.sort_order) || 0,
                  }),
                () => setNewCategory({ name: "", slug: "", sort_order: "0" }),
              )
            }
            className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700 disabled:opacity-50"
          >
            {t("addCategory")}
          </button>
        </div>

        <ul className="divide-y divide-slate-100">
          {categories.map((category) => (
            <li key={category.id} className="flex flex-wrap items-center gap-3 px-4 py-3 text-sm">
              {editing?.type === "category" && editing.id === category.id ? (
                <>
                  <input
                    value={editing.name}
                    onChange={(event) => setEditing({ ...editing, name: event.target.value })}
                    className="rounded-lg border border-slate-300 px-2 py-1"
                  />
                  <input
                    value={editing.slug}
                    onChange={(event) => setEditing({ ...editing, slug: event.target.value })}
                    className="rounded-lg border border-slate-300 px-2 py-1"
                  />
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() =>
                      run(() =>
                        updateCategory(category.id, {
                          name: editing.name.trim(),
                          slug: editing.slug.trim(),
                        }),
                      )
                    }
                    className="text-blue-700 hover:underline"
                  >
                    {t("save")}
                  </button>
                  <button type="button" onClick={() => setEditing(null)} className="text-slate-600">
                    {t("cancel")}
                  </button>
                </>
              ) : (
                <>
                  <span className="font-medium text-slate-900">{category.name}</span>
                  <code className="text-xs text-slate-500">{category.slug}</code>
                  <span className="text-xs text-slate-400">#{category.sort_order}</span>
                  <span
                    className={`rounded-full px-2 py-0.5 text-xs ${
                      category.is_active ? "bg-green-50 text-green-700" : "bg-slate-100 text-slate-500"
                    }`}
                  >
                    {category.is_active ? t("active") : t("inactive")}
                  </span>

                  <span className="ml-auto flex gap-3 text-xs">
                    <button
                      type="button"
                      onClick={() =>
                        setEditing({
                          type: "category",
                          id: category.id,
                          name: category.name,
                          slug: category.slug,
                        })
                      }
                      className="text-blue-700 hover:underline"
                    >
                      {t("edit")}
                    </button>
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() =>
                        run(() =>
                          category.is_active
                            ? deactivateCategory(category.id)
                            : updateCategory(category.id, { is_active: true }),
                        )
                      }
                      className="text-slate-700 hover:underline disabled:opacity-50"
                    >
                      {category.is_active ? t("turnOff") : t("turnOn")}
                    </button>
                  </span>
                </>
              )}
            </li>
          ))}
          {categories.length === 0 ? (
            <li className="px-4 py-4 text-sm text-slate-500">{t("noCategories")}</li>
          ) : null}
        </ul>
      </section>

      <section className="rounded-xl border border-slate-200 bg-white">
        <header className="border-b border-slate-100 px-4 py-3">
          <h2 className="font-semibold text-slate-900">{t("tagTitle")}</h2>
        </header>

        <div className="flex flex-wrap items-end gap-2 border-b border-slate-100 px-4 py-3">
          <label className="flex flex-col gap-1 text-xs">
            <span className="text-slate-500">{t("name")}</span>
            <input
              value={newTag.name}
              onChange={(event) => setNewTag((t) => ({ ...t, name: event.target.value }))}
              className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </label>
          <label className="flex flex-col gap-1 text-xs">
            <span className="text-slate-500">{t("slug")}</span>
            <input
              value={newTag.slug}
              onChange={(event) => setNewTag((t) => ({ ...t, slug: event.target.value }))}
              className="rounded-lg border border-slate-300 px-3 py-2 text-sm"
            />
          </label>
          <button
            type="button"
            disabled={busy || newTag.name.trim() === ""}
            onClick={() =>
              run(
                () => createTag({ name: newTag.name.trim(), slug: newTag.slug.trim() || null }),
                () => setNewTag({ name: "", slug: "" }),
              )
            }
            className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700 disabled:opacity-50"
          >
            {t("addTag")}
          </button>
        </div>

        <ul className="divide-y divide-slate-100">
          {tags.map((tag) => (
            <li key={tag.id} className="flex flex-wrap items-center gap-3 px-4 py-3 text-sm">
              {editing?.type === "tag" && editing.id === tag.id ? (
                <>
                  <input
                    value={editing.name}
                    onChange={(event) => setEditing({ ...editing, name: event.target.value })}
                    className="rounded-lg border border-slate-300 px-2 py-1"
                  />
                  <input
                    value={editing.slug}
                    onChange={(event) => setEditing({ ...editing, slug: event.target.value })}
                    className="rounded-lg border border-slate-300 px-2 py-1"
                  />
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() =>
                      run(() =>
                        updateTag(tag.id, { name: editing.name.trim(), slug: editing.slug.trim() }),
                      )
                    }
                    className="text-blue-700 hover:underline"
                  >
                    {t("save")}
                  </button>
                  <button type="button" onClick={() => setEditing(null)} className="text-slate-600">
                    {t("cancel")}
                  </button>
                </>
              ) : (
                <>
                  <span className="font-medium text-slate-900">{tag.name}</span>
                  <code className="text-xs text-slate-500">{tag.slug}</code>
                  <span
                    className={`rounded-full px-2 py-0.5 text-xs ${
                      tag.is_active === false ? "bg-slate-100 text-slate-500" : "bg-green-50 text-green-700"
                    }`}
                  >
                    {tag.is_active === false ? t("inactive") : t("active")}
                  </span>

                  <span className="ml-auto flex gap-3 text-xs">
                    <button
                      type="button"
                      onClick={() =>
                        setEditing({ type: "tag", id: tag.id, name: tag.name, slug: tag.slug })
                      }
                      className="text-blue-700 hover:underline"
                    >
                      {t("edit")}
                    </button>
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() =>
                        run(() =>
                          tag.is_active === false
                            ? updateTag(tag.id, { is_active: true })
                            : deactivateTag(tag.id),
                        )
                      }
                      className="text-slate-700 hover:underline disabled:opacity-50"
                    >
                      {tag.is_active === false ? t("turnOn") : t("turnOff")}
                    </button>
                  </span>
                </>
              )}
            </li>
          ))}
          {tags.length === 0 ? (
            <li className="px-4 py-4 text-sm text-slate-500">{t("noTags")}</li>
          ) : null}
        </ul>
      </section>
    </div>
  );
}
