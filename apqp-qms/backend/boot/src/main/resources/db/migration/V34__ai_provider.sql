-- Add an explicit AI provider while preserving all existing cloud/OpenAI-compatible rows.
ALTER TABLE sys_ai_config
    ADD COLUMN provider VARCHAR(32) NOT NULL DEFAULT 'OPENAI_COMPATIBLE';

-- Ollama may be used without a key; if a local auth proxy is configured, its key stays separate
-- from the cloud provider key so switching providers cannot leak credentials across endpoints.
ALTER TABLE sys_ai_config
    ADD COLUMN ollama_api_key VARCHAR(500);
