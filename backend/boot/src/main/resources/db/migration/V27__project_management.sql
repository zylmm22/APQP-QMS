-- Historical projects have no complete write history; protect them conservatively.
ALTER TABLE apqp_project ADD COLUMN business_started INTEGER NOT NULL DEFAULT 1;

CREATE TABLE apqp_project_visibility (
    id BIGINT NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    project_id BIGINT NOT NULL,
    hidden INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    deleted INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_project_visibility ON apqp_project_visibility (user_id, project_id);
CREATE INDEX idx_project_visibility_project ON apqp_project_visibility (project_id);
