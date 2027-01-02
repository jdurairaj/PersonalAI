# PersonalAI — Design Document

| | |
|---|---|
| **Status** | v0.1 in progress — M1 and M2 implemented |
| **Owner** | Project maintainers |
| **Last updated** | 2026-12-31 (M2 implemented: encryption, hybrid search, opt-in MCP) |
| **License** | Apache-2.0 (open source) |
| **Target release** | v0.1.0 — early Feb 2027 |

---

## 1. Summary

PersonalAI is an open-source, local-first personal AI that **remembers things for you**. It extracts facts from what you tell it, keeps them encrypted, resolves contradictions over time, and recalls them on demand — from its web UI, CLI or REST API, and optionally from Claude or any MCP-compatible app.

**Fully local by default:** storage, embeddings and answers all run on your machine (Postgres + Ollama). Integrations that could send memories to a cloud AI app, such as the MCP server, are **off until you turn them on** (see §6.1).

It runs on your own machine with one `docker compose up`, and the same stack deploys to AWS or GCP later.

The assistant's name is **configurable** (see §6), so each user can call their agent whatever they like — "Hey Iyal", "Hey Jarvis", etc.

**Diagrams in this document**

| Diagram | Section |
|---|---|
| Architecture (block diagram) | §3 |
| Interaction block diagram | §3.1 |
| ER diagram | §5 |
| Sequence: remember / ingest | §7.1 |
| Sequence: unlock | §7.2 |
| Sequence: recall and chat | §7.3 |
| Sequence: review queue | §7.4 |
| Sequence: forget, export, delete account | §7.5 |

## 2. Goals and non-goals

### Goals
- **Remember and recall** personal facts, preferences, events and notes with sources.
- **Learn automatically** from conversations (fact extraction) while letting the user review uncertain facts.
- **Stay current** — detect contradictions and supersede old facts while keeping history.
- **Private by default** — fully local out of the box, per-record encryption, user-owned keys, export and delete. Nothing leaves the machine unless the user opts in.
- **Work everywhere** — web UI, CLI, REST, plus opt-in MCP (Claude Desktop, Cursor, etc.) — all on one core.
- **Same stack local and cloud** — Postgres + pgvector in both.
- **Easy to adopt** — one-command install, clear docs, permissive license.

### Non-goals (v1)
- Training or fine-tuning models (possible later from accumulated Q&A).
- Multi-user SaaS, billing, teams (v3+).
- Mobile apps (later).
- Zero-knowledge cloud mode (v4).

## 3. Architecture

```mermaid
flowchart TB
    subgraph Clients
        MCP["AI apps via MCP<br/>(Claude, Cursor)"]
        WEB["Web UI<br/>(React + Vite)"]
        CLI["CLI<br/>(Picocli, native)"]
        REST["REST API"]
    end

    subgraph Core["PersonalAI core — Spring Boot"]
        AGENT["Agent / Chat<br/>(persona from config)"]
        INGEST["Ingest & extraction<br/>facts, dedupe, conflicts"]
        RET["Retrieval<br/>vector + keyword + time"]
        CRYPTO["Crypto & keys<br/>Tink, per-user DEK"]
        GOV["Governance<br/>edit, forget, export, audit"]
    end

    DB[("Postgres + pgvector<br/>encrypted records, RLS")]
    LLM["Model provider<br/>Ollama / OpenAI / Anthropic"]

    MCP --> Core
    WEB --> Core
    CLI --> Core
    REST --> Core
    Core --> DB
    Core --> LLM
```

### 3.1 Interaction block diagram

How each interface talks to the core, and how the core modules work with storage, keys and models. Numbers show the usual order for a write followed by a recall.

```mermaid
flowchart LR
    U(("User"))

    subgraph IF["Interfaces"]
        direction TB
        MCPC["MCP client<br/>Claude Desktop / Cursor"]
        UI["Web UI"]
        CL["CLI"]
    end

    subgraph API["API layer — Spring Boot"]
        direction TB
        MCPS["MCP server<br/>stdio + HTTP"]
        RC["REST controllers"]
        AUTH["Session & unlock guard"]
    end

    subgraph CORE["Core services"]
        direction TB
        AG["Agent service<br/>persona = agent.name"]
        IN["Ingest service"]
        EX["Extractor"]
        CLS["Conflict classifier"]
        RT["Retrieval service"]
        GV["Governance service"]
        KS["Key service"]
    end

    subgraph INFRA["Infrastructure"]
        direction TB
        PG[("Postgres + pgvector")]
        OL["Ollama / hosted LLM"]
        KM["Key store<br/>OS keychain / KMS"]
    end

    U --> MCPC & UI & CL
    MCPC -->|1 tool call| MCPS
    UI -->|REST| RC
    CL -->|REST| RC
    MCPS --> AUTH
    RC --> AUTH
    AUTH -->|2 unlocked?| KS
    KS <-->|unwrap key| KM
    AUTH -->|3 remember / ingest| IN
    IN -->|4 extract facts| EX
    EX -->|LLM call| OL
    IN -->|5 find similar| RT
    IN -->|6 classify| CLS
    CLS -->|LLM call| OL
    IN -->|7 encrypt| KS
    IN -->|8 write| PG
    AUTH -->|recall / chat| AG
    AG -->|9 search| RT
    RT -->|embed query| OL
    RT -->|10 hybrid query| PG
    RT -->|11 decrypt| KS
    AG -->|12 answer with citations| OL
    AUTH -->|forget / export / edit| GV
    GV --> PG
    GV --> KS
```

### 3.2 Components

| Component | Responsibility |
|---|---|
| **API layer** | MCP server, REST controllers, auth/session, request validation |
| **Agent / Chat** | Builds prompts with the configured persona, calls retrieval, answers with citations. Each memory in the prompt shows when it was stored (`yyyy-MM-dd HH:mm` in `PERSONALAI_TIME_ZONE`); when memories conflict, the system prompt tells the model the most recently stored one is current |
| **Ingest & extraction** | Turns raw text or conversations into atomic facts; dedupe; contradiction handling; review queue |
| **Retrieval** | Hybrid search: pgvector similarity + Postgres full-text + recency boost; re-ranking |
| **Crypto & keys** | Envelope encryption; passphrase unlock (Argon2id); key caching in memory only |
| **Governance** | Edit, forget (hard delete), export, audit log, history of superseded facts |
| **Storage** | Repository interfaces + Postgres implementation + Flyway migrations |
| **Model adapters** | Chat + embedding providers behind one interface (Spring AI) |

## 4. Technology stack

| Layer | Choice | Rationale |
|---|---|---|
| Language / framework | **Java 21, Spring Boot 4.2, Spring AI 2.1** | Owner's core strength; strong typing; Spring AI has MCP server, Ollama/OpenAI/Anthropic clients and PgVectorStore |
| MCP | Spring AI MCP server starter (stdio + HTTP/SSE) | First-class MCP support |
| Database | **PostgreSQL 16 + pgvector** (HNSW index) | Same stack local + cloud; hybrid search; RLS; JSONB; temporal columns |
| Migrations | Flyway | Versioned, repeatable schema |
| Data access | Spring `JdbcClient` (plain SQL) | Explicit SQL for pgvector and hybrid queries; no ORM |
| Encryption | **Google Tink** (AEAD AES-256-GCM), Argon2id via Bouncy Castle | Vetted library; KMS envelope support for cloud |
| Local models | **Ollama** — chat (e.g. Llama/Qwen 8B), embeddings (`nomic-embed-text`) | Offline and private by default |
| Hosted models (optional) | OpenAI, Anthropic | Better extraction quality when the user opts in |
| CLI | **Picocli** + GraalVM native image | Fast startup, single binary |
| Web UI | **React + Vite + TypeScript**, served by Spring Boot | Simple single deployable |
| Packaging | Docker Compose (app + Postgres + Ollama) | One-command install |
| Tests | JUnit 5, Testcontainers (Postgres), WireMock for model APIs | Real-database integration tests |
| Evals | Python scripts in `evals/` | Reuse Python eval ecosystem |
| CI | GitHub Actions | Build, test, image publish |

## 5. Data model

```mermaid
erDiagram
    USERS ||--o{ MEMORIES : owns
    USERS ||--o{ ENTITIES : owns
    USERS ||--o{ SOURCES : owns
    USERS ||--o{ AUDIT_LOG : generates
    USERS ||--o| SETTINGS : configures
    SOURCES ||--o{ MEMORIES : produces
    MEMORIES ||--o{ MEMORY_ENTITIES : links
    ENTITIES ||--o{ MEMORY_ENTITIES : links
    MEMORIES |o--o| MEMORIES : superseded_by
    MEMORIES ||--o{ AUDIT_LOG : tracked_in

    SETTINGS {
        uuid user_id PK
        text agent_name
        text persona
        jsonb model_config
        text security_mode
        timestamptz updated_at
    }
    MEMORY_ENTITIES {
        uuid memory_id PK
        uuid entity_id PK
        text role
    }

    USERS {
        uuid id PK
        text display_name
        bytea wrapped_dek
        bytea kdf_salt
        jsonb kdf_params
        timestamptz created_at
    }
    MEMORIES {
        uuid id PK
        uuid user_id FK
        text type
        bytea content_enc
        smallint enc_version
        vector embedding
        tsvector search_tsv
        text_array tags
        uuid source_id FK
        real confidence
        text status
        timestamptz valid_from
        timestamptz valid_to
        uuid superseded_by FK
        timestamptz created_at
        timestamptz updated_at
    }
    ENTITIES {
        uuid id PK
        uuid user_id FK
        text kind
        bytea name_enc
        vector name_embedding
    }
    SOURCES {
        uuid id PK
        uuid user_id FK
        text kind
        text ref
        timestamptz ingested_at
    }
    AUDIT_LOG {
        bigint id PK
        uuid user_id FK
        text action
        uuid memory_id
        text client
        timestamptz ts
    }
```

**Field notes**

- `type`: `fact` · `preference` · `event` · `note`
- Superseding is one SQL statement: lock the old row only if it is still current, insert the new row, set the old row's `status = superseded`, `valid_to = now()`, `superseded_by = new id`. History follows `superseded_by` in both directions (index `memories_superseded_by_idx`, V3).
- `enc_version`: `0` plaintext (rows written before M2), `1` Tink AES-256-GCM. Setup and unlock re-encrypt any `0` rows in batches of 200. The ciphertext is bound to the owner's `user_id` as associated data.
- `status`: `active` · `pending_review` · `superseded` · `rejected`. Only `active` rows are recalled, listed or given to the model.
- Review queue (V4): a memory with `confidence` below `personalai.memory.review-threshold` (0.70) is inserted as `pending_review`. A low-confidence supersede inserts a pending row with `supersedes = old id` and leaves the old row current. Approval is one SQL statement: lock the pending row and the row it replaces (only if still current), set the pending row `active` with `valid_from = now()`, and close the old row as a supersede would; if the old row is no longer current nothing changes (`409`). Reject sets `rejected`.
- `valid_from` / `valid_to`: temporal validity. Current facts have `valid_to IS NULL`.
- `search_tsv`: full-text index. In standard mode it's built from plaintext at write time. Document the privacy trade-off, and let users disable it in strict mode.
- `embedding`: stored in plaintext in standard mode so search works. Treat it as sensitive, because text can be partly rebuilt from embeddings.
- **Row-level security** on every table, keyed by `user_id`.
- `settings.agent_name` overrides `personalai.agent.name` from config when set in the UI. Config gives the default, and the database keeps what the user chose.
- `memory_entities.role`: how the entity appears in the memory, for example `subject`, `location` or `mentioned`.

## 6. Agent persona configuration

The product is **PersonalAI**. The **agent's name and persona are external properties**, so users can address their assistant by any name without code changes.

```yaml
# api/src/main/resources/application.yml (every value can be set by environment variable)
personalai:
  local-user-id: 00000000-0000-0000-0000-000000000001   # single local user until v0.3
  agent:
    name: ${PERSONALAI_AGENT_NAME:Iyal}          # what you call your assistant
    wake-words: ${PERSONALAI_WAKE_WORDS:}         # optional aliases, comma-separated
    persona: ${PERSONALAI_AGENT_PERSONA:concise, warm, precise}
    greeting: "Hi, I'm {name}. What should I remember?"
  embedding:
    dimensions: ${PERSONALAI_EMBEDDING_DIMENSIONS:768}  # must match the embedding model
  memory:
    recall-top-k: 8
    # dedupe-threshold: 0.92                 (M3)
    review-threshold: ${PERSONALAI_REVIEW_THRESHOLD:0.70}   # less confident memories wait for review
  security:
    mode: ${PERSONALAI_SECURITY_MODE:standard}   # standard | strict (no plaintext FTS)

# Models are chosen with Spring AI properties:
spring.ai:
  model:
    embedding: ollama
    chat: none          # enabled in M5 (chat), M3 uses it for extraction
  ollama:
    base-url: ${OLLAMA_BASE_URL:http://localhost:11434}
    embedding.model: ${PERSONALAI_EMBEDDING_MODEL:nomic-embed-text}
```

`GET /api/agent` returns the configured name, wake words, persona and greeting, so every client shows the same name.

Where the name is used:

| Surface | Behavior |
|---|---|
| System prompt | `You are {name}, {user}'s personal memory assistant…` |
| Web UI | Header, chat bubbles and greeting show `{name}` |
| CLI | `personalai` binary, plus an optional alias: `personalai alias install` creates a `{name}` command (for example `iyal recall "…"`) |
| MCP | Server name `personalai`; tool descriptions mention `{name}` so the host model refers to it by name |
| Voice (future) | Wake word = `{name}` + `wake-words` |

Set `PERSONALAI_AGENT_NAME=Jarvis` and restart, and everything renames itself.

### 6.1 Privacy modes

PersonalAI ships **fully local**. The user opts in to anything that can send memory content off the machine.

| Mode | Clients | Models | What leaves the machine | Default |
|---|---|---|---|---|
| **Fully local** | Web UI, CLI, REST (`/api/ask`, `/api/recall`) | Ollama for embeddings, extraction and answers | Nothing | ✅ On |
| **Convenience (MCP)** | Claude Desktop, Cursor and other MCP apps | The client app's own model (often in the cloud) | Only the memories returned to that app in a chat | ⬜ Off |
| **Hosted models** | Any | OpenAI / Anthropic for extraction or answers | The text sent to that provider | ⬜ Off |

```yaml
personalai:
  mcp:
    enabled: ${PERSONALAI_MCP_ENABLED:false}   # opt-in convenience mode
```

Transport is streamable HTTP at `/mcp` on 127.0.0.1. Claude Desktop, which speaks stdio, connects through `mcp-remote`. When MCP is off, the tool bean isn't created and `/mcp` returns 404 (covered by `McpDisabledByDefaultTest`).

When an opt-in mode is on, the app logs a startup notice saying what can leave the machine.

## 7. Core flows

### 7.1 Remember / ingest

```mermaid
sequenceDiagram
    participant C as Client (MCP/UI/CLI)
    participant A as API
    participant X as Extractor (LLM)
    participant R as Retrieval
    participant K as Crypto
    participant D as Postgres

    C->>A: remember(text) / ingest(conversation)
    A->>X: extract atomic facts (JSON schema)
    X-->>A: facts[type, content, entities, confidence]
    loop each fact
        A->>R: find similar active memories (top 5)
        A->>X: classify vs. similar → NEW | DUPLICATE | UPDATE | CONTRADICTION
        alt confidence < review threshold
            A->>D: insert status=pending_review
        else NEW
            A->>K: encrypt content
            A->>D: insert active memory + embedding
        else DUPLICATE
            A->>D: merge (bump confidence, add source)
        else UPDATE / CONTRADICTION
            A->>D: old.valid_to=now, old.superseded_by=new, insert new
        end
        A->>D: audit_log(write)
    end
    A-->>C: summary (added, merged, superseded, pending)
```

**Extraction prompt contract (JSON schema):**

```json
{
  "facts": [{
    "type": "fact|preference|event|note",
    "content": "string, one atomic statement, third person",
    "entities": [{"name": "string", "kind": "person|place|org|project|thing"}],
    "confidence": 0.0,
    "valid_from": "ISO date or null"
  }]
}
```

### 7.2 Unlock (start of session)

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant A as API
    participant K as Key service
    participant S as Key store (keychain / KMS)
    participant D as Postgres

    C->>A: unlock(passphrase)
    A->>D: load wrapped_dek, kdf_salt, kdf_params
    A->>K: derive KEK = Argon2id(passphrase, salt)
    K->>K: unwrap DEK with KEK (AES-GCM)
    alt wrong passphrase
        K-->>A: auth tag failure
        A->>D: audit_log(unlock_failed)
        A-->>C: 401 locked (rate-limited)
    else success
        K->>K: hold DEK in memory, start idle timer
        opt remember this device
            K->>S: store wrapped session key
        end
        A->>D: audit_log(unlock)
        A-->>C: session token (short-lived)
    end
    Note over K: DEK wiped on timeout, lock or shutdown
```

### 7.3 Recall and chat

```mermaid
sequenceDiagram
    autonumber
    participant C as Client (MCP/UI/CLI)
    participant A as API
    participant G as Agent service
    participant R as Retrieval
    participant M as Model provider
    participant D as Postgres
    participant K as Key service

    C->>A: recall(query) or chat(message)
    A->>A: check session unlocked
    A->>G: handle(query)
    G->>R: search(query, k)
    R->>M: embed(query)
    M-->>R: query vector
    par vector search
        R->>D: ORDER BY embedding <=> q LIMIT 30
    and keyword search
        R->>D: search_tsv @@ websearch_to_tsquery(q) LIMIT 30
    end
    D-->>R: candidates (active, valid_to IS NULL)
    R->>R: fuse with RRF + recency boost, top k
    R->>K: decrypt top k contents
    K-->>R: plaintext memories
    R-->>G: memories + source, date, confidence
    alt recall
        G-->>A: memories
    else chat
        G->>M: prompt(persona = agent.name, memories, question)
        M-->>G: answer citing memory ids
        G-->>A: answer + cited memories
    end
    A->>D: audit_log(read, ids)
    A-->>C: response
```

Ranking steps:

1. Embed the query.
2. Hybrid candidate search limited to `status='active' AND valid_to IS NULL`:
   - vector: `embedding <=> :q` (HNSW), top 30
   - keyword: `search_tsv` matched against the query's terms OR-ed together, ranked by `ts_rank_cd`, top 30 (skipped in strict mode)
3. Fuse with reciprocal rank fusion: `rrf = 1.0/(60+rank_vector) + 1.0/(60+rank_keyword)`, then apply a small recency boost, `rrf·(1 + 0.01·0.5^(age_days/180))`, so recency only breaks near-ties. All four numbers are configurable under `personalai.memory`. The result is divided by the best possible value (first in both lists, brand new), so the API's `score` is 0–1 and always descending. Raw cosine is returned separately as `similarity`.
4. Decrypt the top *k* and return them with source, date and confidence.
5. Chat mode: the LLM answers only from the retrieved memories and cites memory IDs.

### 7.4 Review queue

```mermaid
sequenceDiagram
    autonumber
    participant U as User (UI/CLI)
    participant A as API
    participant V as Governance
    participant K as Key service
    participant D as Postgres

    U->>A: GET /api/review
    A->>D: select status = pending_review
    A->>K: decrypt contents
    A-->>U: pending facts + proposed action (new / update)
    alt approve
        U->>A: approve(id)
        A->>V: apply proposed action
        V->>D: status = active, supersede old fact if update
    else edit then approve
        U->>A: approve(id, edited text)
        A->>K: encrypt edited text
        V->>D: update content_enc + re-embed, status = active
    else reject
        U->>A: reject(id)
        V->>D: status = rejected
    end
    A->>D: audit_log(review)
    A-->>U: updated queue
```

Implemented in M3 (3.4): `GET /api/review` (each pending memory with the memory it would replace), approve and reject. Not yet: edit then approve, and the `audit_log` entry (M4 governance).

### 7.5 Forget and export

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant A as API
    participant V as Governance
    participant R as Retrieval
    participant K as Key service
    participant D as Postgres

    alt forget by id
        C->>A: forget(id)
        A->>V: delete(id, cascade = config)
        V->>D: DELETE memory (+ superseded chain) and links
    else forget by query
        C->>A: forget(query)
        A->>R: search(query)
        A-->>C: preview matches
        C->>A: confirm(ids)
        A->>V: delete(ids)
        V->>D: DELETE rows
    else export
        C->>A: export()
        A->>D: select all memories, history, entities
        A->>K: decrypt all
        A-->>C: JSON + Markdown file
    else delete account
        C->>A: delete_account(confirm)
        A->>K: destroy DEK
        A->>D: DELETE user rows
        Note over D: backups become unreadable without the DEK
    end
    A->>D: audit_log(action)
```

Rules:
- `forget(id)`: hard delete of the row plus its superseded chain (configurable), with an audit entry.
- `forget(query)`: preview the matches, then confirm.
- `export()`: decrypted JSON plus Markdown, including history.
- **Account delete:** destroy the wrapped data key. All records become unreadable at once, including copies in backups.

## 8. Interfaces

### 8.1 MCP tools (v1)

| Tool | Input | Output |
|---|---|---|
| `remember` | `text`, `tags?` | created / merged / superseded summary |
| `ingest` | `conversation` (text or messages) | extraction summary + pending-review count |
| `recall` | `query`, `k?` | memories with source, date, confidence |
| `forget` | `id` or `query` | deleted count (query requires confirmation) |
| `list` | `type?`, `tag?`, `since?`, `status?` | memories |
| `export` | — | file path / JSON |

The MCP server is **disabled by default** (`personalai.mcp.enabled=false`). When it's turned on, it binds to localhost only, and the README explains that recalled memories become part of the cloud AI app's conversation. See §6.1.

### 8.2 REST (v1)
`GET /api/agent` · `POST /api/memories` · `POST /api/ingest` · `GET /api/recall?q=` · `GET /api/memories` · `PATCH /api/memories/{id}` · `DELETE /api/memories/{id}` · `GET /api/review` · `POST /api/review/{id}/approve|reject` · `GET /api/export` · `POST /api/ask` · `GET /api/vault` · `POST /api/vault/setup|unlock|lock`

Implemented so far: `agent`, `memories` (POST, GET), `memories/{id}/supersede`, `memories/{id}/history`, `review` (GET, approve, reject), `recall`, `ask`, `extract`, `classify`, `vault/*`. Vault errors map to `423` locked, `409` not set up / already set up, `401` wrong passphrase; approving a replacement of a memory that is no longer current is `409`.

### 8.3 CLI (v1)
```
personalai unlock
personalai remember "Sam goes to Maple Grove Middle School" --tag family
personalai recall "where does Sam go to school"
personalai ingest chat.txt
personalai list --tag travel --since 2026-01-01
personalai review            # approve/reject pending facts
personalai forget <id>
personalai export --out memories.json
personalai alias install     # creates a command named after agent.name
```

### 8.4 Web UI (v1)

| Page | Purpose |
|---|---|
| **Chat** | Talk to `{agent.name}`. Answers show the memories used as sources |
| **Memories** | Search, filter by type or tag, edit, forget |
| **Review** | Approve or reject extracted facts below the confidence cutoff |
| **History** | Timeline of superseded facts, with undo |
| **Settings** | Agent name, persona, models, passphrase, export |

## 9. Security design

| Layer | Local | Cloud (v3) |
|---|---|---|
| Disk | FileVault / LUKS | Provider encryption at rest (KMS key) |
| Transit | Bind to localhost | TLS 1.3 end to end, including the database connection |
| Records | Tink AEAD **AES-256-GCM** on `content_enc` and `name_enc` | Same |
| Data key (DEK) | Random per user (Tink AES-256-GCM keyset), wrapped by a **KEK derived from the passphrase with Argon2id** (m=64 MiB, t=3, p=1; parameters stored per user) | Wrapped by **cloud KMS** (standard) or the passphrase key (zero-knowledge, v4) |
| Key in memory | Unwrapped only after `unlock`; held in memory and dropped after 30 min idle, on `lock` or on restart; passphrase `char[]` wiped after use; never logged | Same; an enclave option comes in v4 |
| Secrets | `.env` plus the OS keychain | Secrets Manager / Vault |
| Access control | Single user; localhost | Passkeys / OAuth; short-lived JWT; RLS |
| Audit | Every read, write, forget and decrypt | Same, plus shipped to the log pipeline |
| Delete | Hard delete; destroying the key deletes the account | Same |

**Threat model (v1):** protects against a stolen disk, database dump or backup, and against casual access on a shared machine. It doesn't protect against a fully compromised host while the store is unlocked. That's documented, and the v4 enclave mode addresses it.

**Rules:** use vetted libraries only (Tink, Bouncy Castle) and never write custom crypto. Rotate keys by re-wrapping data keys.

## 10. Deployment

### Local (v1)
```yaml
# compose.yaml (repo root) — see the file for the full version
services:
  db:
    image: pgvector/pgvector:pg16
    volumes: [pgdata:/var/lib/postgresql/data]
  ollama:
    image: ollama/ollama
    volumes: [ollama:/root/.ollama]
  app:
    build: .                      # a published image (ghcr.io) comes with v0.1.0
    environment:
      PERSONALAI_AGENT_NAME: Iyal
      SPRING_DATASOURCE_URL: jdbc:postgresql://db:5432/personalai
    ports: ["127.0.0.1:8080:8080"]
    depends_on: [db, ollama]
volumes: { pgdata: {}, ollama: {} }
```

### Cloud (v3)
App on ECS Fargate or Cloud Run, the database on RDS/Aurora or Cloud SQL with pgvector, KMS for data keys, Terraform in `deploy/terraform/{aws,gcp}`.

## 11. Repository layout

```
PersonalAI/
├── docs/            DESIGN.md, PLAN.md, ADRs
├── core/            domain model, services, ports (interfaces), exceptions
├── security/        Tink key vault, Argon2id key derivation
├── storage/         postgres implementations of the ports, flyway migrations
├── models/          model provider adapters (Spring AI)
├── api/             MCP server, REST controllers, Spring Boot app
├── cli/             Picocli app (native image)
├── web/             React + Vite UI
├── compose.yaml     local stack: app + Postgres/pgvector + Ollama
├── Dockerfile
├── deploy/          terraform (aws, gcp) — v0.3
├── evals/           recall + contradiction test sets, Python scripts
├── .github/         CI workflows
├── LICENSE          Apache-2.0
└── README.md
```

## 12. Quality and evaluation

| Check | Target for v1 |
|---|---|
| Recall@5 on a 50-question personal test set | ≥ 80% |
| Contradiction handling on 15 update scenarios | ≥ 80% correctly superseded |
| Duplicate rate after ingesting the same chat twice | 0 new active rows |
| `content_enc` contains no plaintext | Verified by integration test |
| Same query returns the same results over MCP, REST, CLI and UI | Verified by contract test |
| Clean install to first recall | < 5 minutes on macOS |

## 13. Risks and mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Small local models make extraction and contradiction mistakes | Wrong or missing memories | Review queue, confidence threshold, opt-in stronger model, eval set |
| Plaintext embeddings and full-text index leak meaning | Privacy | Document the trade-off, offer strict mode, zero-knowledge later |
| Scope creep (4 interfaces in v1) | Slipped release | Keep the UI basic in v1, with fixed weekend milestones |
| The name "PersonalAI" overlaps an existing company (Personal.ai) | Trademark or confusion | Check before the public launch; the configurable agent name gives a fallback brand |
| Open-source terms in the employment agreement | Legal | Check the employer's open-source policy before publishing |
| JVM footprint | Adoption | GraalVM native images for the CLI, and the app later |

## 14. Roadmap

| Version | Scope |
|---|---|
| **v0.1 (v1)** | MCP + REST + CLI + basic web UI; extraction; contradiction handling; review queue; encryption; forget, export and audit; Docker Compose |
| v0.2 | People, places and projects (entity graph); UI polish; better ranking |
| v0.3 | Importers (notes, files, email); cloud deploy (AWS/GCP); multiple users; KMS; passkeys |
| v0.4 | Zero-knowledge mode (recall on device or in an enclave); public LongMemEval / LoCoMo benchmark |
| Later | Voice with a wake word of `{agent.name}`; mobile; LoRA fine-tuning on accumulated Q&A |

## 15. Open decisions

| # | Decision | Options | Owner | Status |
|---|---|---|---|---|
| D1 | Data access | Spring Data JDBC vs jOOQ | Maintainers | Decided: Spring `JdbcClient` (M1) |
| D2 | Default local chat model | Llama 3.1 8B vs Qwen 8B | Maintainers | Decided: `qwen3:8b` (configurable via `PERSONALAI_CHAT_MODEL`); revisit with the M6 eval set |
| D3 | `forget` cascade | Delete the superseded chain vs keep it | Maintainers | Open |
| D4 | Strict-mode default | Off (better search) vs on (more private) | Maintainers | Open |
| D5 | Default agent name | Iyal vs another | Maintainers | Open |
| D6 | Public brand name check | Keep "PersonalAI" vs rename before launch | Maintainers | Open |
| D7 | Default privacy mode | Fully local vs MCP on by default | Maintainers | Decided: fully local; MCP opt-in (2026-12-31) |
| D8 | When natural-language answers arrive | `/api/ask` in M3 vs M5 | Maintainers | Decided: M3, local Ollama chat model |
