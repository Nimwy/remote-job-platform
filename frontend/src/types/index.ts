export interface User {
  id: number;
  role: "hr" | "admin";
  name: string;
  email: string;
  company_name: string | null;
  avatar: string | null;
  status: "pending" | "active" | "blocked";
}

export interface Category {
  id: number;
  name: string;
  slug: string;
  sort_order?: number;
  is_active?: boolean;
}

export interface Tag {
  id: number;
  name: string;
  slug: string;
  is_active?: boolean;
}

export interface Contact {
  channel: "zalo" | "telegram" | "linkedin" | "phone" | "email";
  value: string;
}

export interface JobListItem {
  id: number;
  title: string;
  slug: string;
  company_name: string;
  company_slug: string;
  category: Category;
  job_type: "fulltime" | "parttime" | "freelance" | "contract";
  location: string | null;
  timezone: string | null;
  salary_min: number | null;
  salary_max: number | null;
  currency: string | null;
  tags: string[];
  tag_slugs: string[];
  created_at: string;
}

export interface JobDetail extends JobListItem {
  description: string;
  requirements: string;
  views: number;
  expires_at: string | null;
  contacts: Contact[];
}

export interface HrJob {
  id: number;
  title: string;
  slug: string;
  category: Category;
  job_type: "fulltime" | "parttime" | "freelance" | "contract";
  location: string | null;
  timezone: string | null;
  salary_min: number | null;
  salary_max: number | null;
  currency: string | null;
  description: string;
  requirements: string;
  status: "draft" | "pending" | "approved" | "rejected" | "closed" | "hidden" | "expired";
  rejection_reason: string | null;
  views: number;
  expires_at: string | null;
  tags: string[];
  created_at: string;
  updated_at: string;
}

export interface AdminJob extends HrJob {
  company_name: string;
  hr_id: number;
}

export interface AdminUser {
  id: number;
  name: string;
  email: string;
  company_name: string | null;
  status: "pending" | "active" | "blocked";
  created_at: string;
  job_count: number;
}

export interface HrProfile {
  id: number;
  name: string;
  email: string;
  company_name: string | null;
  avatar: string | null;
  status: string;
  contacts: Contact[];
}

export interface PaginatedResponse<T> {
  items: T[];
  page: number;
  page_size: number;
  total: number;
  total_pages: number;
}

export interface ChatCitation {
  id: number;
  title: string;
  url: string;
}

export interface ChatHistoryMessage {
  role: "user" | "assistant";
  content: string;
  citations?: ChatCitation[];
  created_at?: string;
}

export interface ChatHistoryResponse {
  messages: ChatHistoryMessage[];
}

export interface ChatRequestPayload {
  message: string;
  locale?: string;
}

export interface ChatResponse {
  answer: string;
  citations: ChatCitation[];
  degraded: boolean;
  conversation_id?: string | null;
}

export type ChatStreamStage =
  | "retrieving"
  | "thinking"
  | "tools"
  | "deterministic"
  | "generating";

export interface ChatStreamDonePayload {
  answer: string;
  citations: ChatCitation[];
  degraded: boolean;
  conversation_id?: string | null;
  mode?: string | null;
}

export type ChatProvider = "ollama" | "openai" | "deepseek" | "gemini" | "custom";

export type ChatSettingsSource = "db" | "env" | "stub";

export interface ChatSettingsResponse {
  provider: ChatProvider;
  base_url: string;
  model: string;
  enabled: boolean;
  tool_calling_enabled: boolean;
  api_key_configured: boolean;
  api_key_masked: string | null;
  source: ChatSettingsSource;
  updated_at: string | null;
}

export interface ChatSettingsRequest {
  provider: ChatProvider;
  base_url: string;
  model: string;
  api_key?: string;
  enabled?: boolean;
  tool_calling_enabled?: boolean;
}

export interface ChatSettingsTestResponse {
  ok: boolean;
  latency_ms: number;
  message: string;
}

export interface Company {
  name: string;
  slug: string;
  job_count: number;
}

export interface AdminChatConversationSummary {
  id: string;
  created_at: string;
  updated_at: string;
  closed_at: string | null;
  locale: string | null;
  provider: string | null;
  model: string | null;
  prompt_profile: string | null;
  message_count: number;
  last_mode: string | null;
  last_degraded: boolean;
  has_degraded: boolean;
  has_tools: boolean;
  first_message: string | null;
  last_message: string | null;
}

export interface AdminChatMessage {
  id: number;
  role: "user" | "assistant";
  content: string;
  citations: ChatCitation[];
  provider: string | null;
  model: string | null;
  prompt_profile: string | null;
  locale: string | null;
  mode: string | null;
  degraded: boolean;
  latency_ms: number | null;
  system_prompt: string | null;
  tool_trace: unknown;
  request_meta: unknown;
  created_at: string;
}

export interface AdminChatConversationDetail {
  id: string;
  created_at: string;
  updated_at: string;
  closed_at: string | null;
  locale: string | null;
  provider: string | null;
  model: string | null;
  prompt_profile: string | null;
  message_count: number;
  last_mode: string | null;
  last_degraded: boolean;
  has_degraded: boolean;
  has_tools: boolean;
  messages: AdminChatMessage[];
}
