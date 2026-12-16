export type Category = {
  id: number;
  name: string;
  slug: string;
};

export type CatalogCategory = Category & {
  sort_order: number;
  is_active: boolean;
};

export type Tag = {
  id: number;
  name: string;
  slug: string;
  is_active?: boolean;
};

export type ContactInfo = {
  channel: string;
  value: string;
};

export type JobListItem = {
  id: number;
  title: string;
  slug: string;
  company_name: string;
  category: Category;
  job_type: string;
  location: string | null;
  timezone: string | null;
  salary_min: number | null;
  salary_max: number | null;
  currency: string | null;
  tags: string[];
  tag_slugs: string[];
  created_at: string;
};

export type JobDetail = JobListItem & {
  description: string;
  requirements: string;
  views: number;
  expires_at: string | null;
  contacts: ContactInfo[];
};

export type PageResponse<T> = {
  items: T[];
  page: number;
  page_size: number;
  total: number;
  total_pages: number;
};

export type ApiErrorBody = {
  error?: {
    code?: string;
    message?: string;
    details?: { field: string; reason: string }[] | null;
  };
};

export type HrProfile = {
  id: number;
  name: string;
  email: string;
  company_name: string | null;
  avatar: string | null;
  status: string;
  profile_version: number;
  contacts: ContactInfo[];
};

export type CurrentUser = {
  id: number;
  role: "hr" | "admin" | string;
  name: string;
  email: string;
  company_name: string | null;
  avatar: string | null;
  status: "pending" | "active" | "blocking" | "blocked" | "unblocking" | string;
  created_at: string;
};

export type HrJob = {
  id: number;
  title: string;
  slug: string;
  category: Category;
  job_type: string;
  location: string | null;
  timezone: string | null;
  salary_min: number | null;
  salary_max: number | null;
  currency: string | null;
  description: string;
  requirements: string;
  status: string;
  rejection_reason: string | null;
  views: number;
  expires_at: string | null;
  tags: string[];
  created_at: string;
  updated_at: string;
};

export type HrStats = {
  total: number;
  draft: number;
  pending: number;
  open: number;
  rejected: number;
  closed: number;
  hidden: number;
  expired: number;
};

export type AdminUser = {
  id: number;
  name: string;
  email: string;
  company_name: string | null;
  status: string;
  job_count: number | null;
  profile_version: number;
  projection_sync: string | null;
  created_at: string;
};

export type AdminJob = {
  id: number;
  title: string;
  slug: string;
  company_name: string;
  hr_id: number;
  category: Category;
  job_type: string;
  location: string | null;
  timezone: string | null;
  salary_min: number | null;
  salary_max: number | null;
  currency: string | null;
  description: string;
  requirements: string;
  status: string;
  rejection_reason: string | null;
  views: number;
  expires_at: string | null;
  tags: string[];
  created_at: string;
  updated_at: string;
};

export type ChatCitation = {
  id: number;
  title: string;
  url: string;
};

export type ChatHistoryMessage = {
  role: "user" | "assistant";
  content: string;
};

export type ChatRequestPayload = {
  message: string;
  locale?: string;
  history?: ChatHistoryMessage[];
};

export type ChatResponse = {
  answer: string;
  citations: ChatCitation[];
  degraded: boolean;
};
