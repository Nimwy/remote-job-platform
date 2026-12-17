CREATE TABLE chat_settings (
    id                INTEGER PRIMARY KEY,
    provider          VARCHAR(20)  NOT NULL,
    base_url          VARCHAR(500) NOT NULL,
    model             VARCHAR(200) NOT NULL,
    api_key_encrypted TEXT,
    enabled           BOOLEAN      NOT NULL DEFAULT true,
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_by        BIGINT,

    CONSTRAINT ck_chat_settings_single_row CHECK (id = 1),
    CONSTRAINT ck_chat_settings_provider
        CHECK (provider IN ('ollama', 'openai', 'deepseek', 'gemini', 'custom'))
);
