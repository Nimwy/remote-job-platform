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
