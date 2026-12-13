export function formatSalary(
  min: number | null,
  max: number | null,
  currency: string | null,
): string {
  if (min === null && max === null) {
    return "Thương lượng";
  }

  const unit = currency ?? "";
  const format = (value: number) =>
    new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 0 }).format(value);

  if (min !== null && max !== null) {
    return `${format(min)} – ${format(max)} ${unit}`.trim();
  }
  if (min !== null) {
    return `Từ ${format(min)} ${unit}`.trim();
  }
  return `Tới ${format(max as number)} ${unit}`.trim();
}

export function formatDate(iso: string): string {
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
  }).format(new Date(iso));
}

const JOB_TYPE_LABELS: Record<string, string> = {
  fulltime: "Full-time",
  parttime: "Part-time",
  freelance: "Freelance",
  contract: "Hợp đồng",
};

export function jobTypeLabel(value: string): string {
  return JOB_TYPE_LABELS[value] ?? value;
}

export function contactHref(channel: string, value: string): string | null {
  if (channel === "email") {
    return `mailto:${value}`;
  }
  if (channel === "phone") {
    return `tel:${value}`;
  }
  if (channel === "telegram") {
    return value.startsWith("@") ? `https://t.me/${value.slice(1)}` : `https://t.me/${value}`;
  }
  return null;
}

export function contactLabel(channel: string): string {
  const labels: Record<string, string> = {
    email: "Email",
    phone: "Điện thoại",
    telegram: "Telegram",
    zalo: "Zalo",
    linkedin: "LinkedIn",
  };
  return labels[channel] ?? channel;
}
