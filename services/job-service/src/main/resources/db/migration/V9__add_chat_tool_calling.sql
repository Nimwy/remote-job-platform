ALTER TABLE chat_settings
    ADD COLUMN tool_calling_enabled BOOLEAN NOT NULL DEFAULT true;
