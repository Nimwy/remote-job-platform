import type { CatalogCategory, Tag } from "@/types/api";

type FilterValues = {
  q?: string;
  category?: string;
  tags?: string;
  job_type?: string;
  salary_min?: string;
  salary_max?: string;
  location?: string;
  timezone?: string;
};

const JOB_TYPES = [
  { value: "", label: "Tất cả loại hình" },
  { value: "fulltime", label: "Full-time" },
  { value: "parttime", label: "Part-time" },
  { value: "freelance", label: "Freelance" },
  { value: "contract", label: "Hợp đồng" },
];

export function FilterBar({
  categories,
  tags,
  values,
}: {
  categories: CatalogCategory[];
  tags: Tag[];
  values: FilterValues;
}) {
  return (
    <form method="get" action="/" className="rounded-xl border border-slate-200 bg-white p-4">
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">Từ khoá</span>
          <input
            type="search"
            name="q"
            defaultValue={values.q ?? ""}
            placeholder="React, Java, ..."
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">Danh mục</span>
          <select
            name="category"
            defaultValue={values.category ?? ""}
            className="rounded-lg border border-slate-300 px-3 py-2"
          >
            <option value="">Tất cả danh mục</option>
            {categories.map((category) => (
              <option key={category.id} value={category.slug}>
                {category.name}
              </option>
            ))}
          </select>
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">Loại hình</span>
          <select
            name="job_type"
            defaultValue={values.job_type ?? ""}
            className="rounded-lg border border-slate-300 px-3 py-2"
          >
            {JOB_TYPES.map((type) => (
              <option key={type.value} value={type.value}>
                {type.label}
              </option>
            ))}
          </select>
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">Địa điểm</span>
          <input
            type="text"
            name="location"
            defaultValue={values.location ?? ""}
            placeholder="Vietnam"
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">Lương từ</span>
          <input
            type="number"
            name="salary_min"
            min={0}
            defaultValue={values.salary_min ?? ""}
            placeholder="1000"
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">Lương tới</span>
          <input
            type="number"
            name="salary_max"
            min={0}
            defaultValue={values.salary_max ?? ""}
            placeholder="3000"
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">Múi giờ</span>
          <input
            type="text"
            name="timezone"
            defaultValue={values.timezone ?? ""}
            placeholder="UTC+7"
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>

        <label className="flex flex-col gap-1 text-sm">
          <span className="text-slate-600">Tag (cách nhau bằng dấu phẩy)</span>
          <input
            type="text"
            name="tags"
            defaultValue={values.tags ?? ""}
            placeholder={tags.slice(0, 3).map((tag) => tag.slug).join(",") || "react,java"}
            className="rounded-lg border border-slate-300 px-3 py-2"
          />
        </label>
      </div>

      <div className="mt-4 flex items-center gap-3">
        <button
          type="submit"
          className="rounded-lg bg-blue-600 px-4 py-2 text-sm font-medium text-white hover:bg-blue-700"
        >
          Tìm việc
        </button>
        <a href="/" className="text-sm text-slate-600 hover:text-slate-900">
          Xoá bộ lọc
        </a>
      </div>
    </form>
  );
}
