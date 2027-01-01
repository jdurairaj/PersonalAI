-- PersonalAI schema v1. See docs/DESIGN.md §5.
-- ${embedding_dimensions} is a Flyway placeholder (personalai.embedding.dimensions, default 768
-- for nomic-embed-text). Changing models with a different size later needs a new migration.

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE users (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    display_name  text        NOT NULL,
    wrapped_dek   bytea,                      -- set in M2 (Tink envelope encryption)
    kdf_salt      bytea,
    kdf_params    jsonb,
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE settings (
    user_id        uuid PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    agent_name     text,                      -- overrides personalai.agent.name when set
    persona        text,
    model_config   jsonb       NOT NULL DEFAULT '{}'::jsonb,
    security_mode  text        NOT NULL DEFAULT 'standard'
                   CHECK (security_mode IN ('standard', 'strict')),
    updated_at     timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE sources (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind         text        NOT NULL CHECK (kind IN ('manual', 'chat', 'file', 'email', 'import')),
    ref          text,
    ingested_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE memories (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type           text        NOT NULL CHECK (type IN ('fact', 'preference', 'event', 'note')),
    content_enc    bytea       NOT NULL,
    embedding      vector(${embedding_dimensions}) NOT NULL,
    search_tsv     tsvector,                  -- NULL in strict security mode
    tags           text[]      NOT NULL DEFAULT '{}',
    source_id      uuid        REFERENCES sources (id) ON DELETE SET NULL,
    confidence     real        NOT NULL DEFAULT 1.0 CHECK (confidence >= 0 AND confidence <= 1),
    status         text        NOT NULL DEFAULT 'active'
                   CHECK (status IN ('active', 'pending_review', 'superseded', 'rejected')),
    valid_from     timestamptz NOT NULL DEFAULT now(),
    valid_to       timestamptz,
    superseded_by  uuid        REFERENCES memories (id) ON DELETE SET NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    CHECK (valid_to IS NULL OR valid_to >= valid_from)
);

-- Vector search over current memories (cosine distance, operator <=>).
CREATE INDEX memories_embedding_hnsw
    ON memories USING hnsw (embedding vector_cosine_ops);
CREATE INDEX memories_search_tsv_gin ON memories USING gin (search_tsv);
CREATE INDEX memories_tags_gin ON memories USING gin (tags);
CREATE INDEX memories_current_idx
    ON memories (user_id, created_at DESC)
    WHERE status = 'active' AND valid_to IS NULL;

CREATE TABLE entities (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         uuid  NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind            text  NOT NULL CHECK (kind IN ('person', 'place', 'org', 'project', 'thing')),
    name_enc        bytea NOT NULL,
    name_embedding  vector(${embedding_dimensions})
);

CREATE TABLE memory_entities (
    memory_id  uuid NOT NULL REFERENCES memories (id) ON DELETE CASCADE,
    entity_id  uuid NOT NULL REFERENCES entities (id) ON DELETE CASCADE,
    role       text NOT NULL DEFAULT 'mentioned',
    PRIMARY KEY (memory_id, entity_id)
);

CREATE TABLE audit_log (
    id         bigserial PRIMARY KEY,
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    action     text        NOT NULL,
    memory_id  uuid,                          -- no FK: entries outlive forgotten memories
    client     text,
    ts         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_log_user_ts_idx ON audit_log (user_id, ts DESC);

-- Single local user for v1 (multi-user arrives in v0.3).
INSERT INTO users (id, display_name)
VALUES ('00000000-0000-0000-0000-000000000001', 'local');
INSERT INTO settings (user_id) VALUES ('00000000-0000-0000-0000-000000000001');
