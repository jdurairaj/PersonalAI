# PersonalAI — Project Plan

**Target:** v0.1.0 release around **Feb 7, 2027**, built over 6 weekends.
**Last updated:** 2027-01-02 · **Overall progress:** █████░░░░░ **55%** (M0–M2 done, M3 at 86%)

Status key: ✅ Done · 🟡 In progress · ⬜ Not started · ⛔ Blocked

---

## 1. High-level plan

| # | Milestone | Dates | Key deliverables | Status | Progress |
|---|---|---|---|---|---|
| M0 | Design and setup | Dec 31, 2026 | Design doc, plan, name, repo folder | ✅ Done | ██████████ 100% |
| M1 | Foundation | Jan 2–3, 2027 | Spring Boot skeleton, Docker Compose, schema, embeddings, `remember` and `recall` (REST) | ✅ Done | ██████████ 100% |
| M2 | MCP and security | Jan 9–10 | Opt-in MCP server (off by default), Tink encryption, passphrase unlock, hybrid search | ✅ Done | ██████████ 100% |
| M3 | Intelligence | Jan 16–17 | Fact extraction, dedupe, contradiction handling, review queue, `ingest`, local answers (`/api/ask`) | 🟡 In progress | ████████░░ 86% |
| M4 | CLI and governance | Jan 23–24 | Picocli CLI, `forget`, `export`, audit log, agent-name alias | ⬜ Not started | ░░░░░░░░░░ 0% |
| M5 | Web UI, part 1 | Jan 30–31 | React app: Chat and Memories pages | ⬜ Not started | ░░░░░░░░░░ 0% |
| M6 | Web UI part 2 and release | Feb 6–7 | Review, History and Settings pages; evals; docs; CI; v0.1.0 | ⬜ Not started | ░░░░░░░░░░ 0% |

**Progress rule:** milestone % = completed tasks ÷ total tasks. Overall % = M0–M6 weighted equally (7 milestones).

## Pending — next up

| Order | Item | Branch | Status |
|---|---|---|---|
| 1 | Live check of 3.3 on the real stack: supersede Lakeview → Hillcrest, history shows both, `/api/ask` answers Hillcrest | `m3-supersede` | ✅ validated live; PR open |
| 2 | **3.4 Review queue**: facts below 0.70 confidence stored as `pending_review`, out of recall until approved; `GET /api/review`, `POST /api/review/{id}/approve\|reject` | `m3-review` | ✅ checked live |
| 2b | `/api/ask`: when memories conflict, prefer the most recent one (dates are already in the prompt; add the rule to the system prompt + a test that the rule is present) | `m3-ask-recency` | ✅ rule + stored time in the user's zone; checked live |
| 3 | **3.5 Ingest**: `POST /api/ingest` + MCP `ingest` — extract → classify → NEW: store, DUPLICATE: skip, UPDATE/CONTRADICTION: supersede, low confidence: review queue; returns an added/merged/superseded/queued summary | `m3-ingest` | ⬜ |
| 4 | M3 wrap-up: README/DESIGN for ingest, M3 marked done | with 3.5 | ⬜ |
| 5 | Extraction and classification eval cases (see the note above §3) | M6 | ⬜ |
| 5b | M6 eval case: two current conflicting facts → the answer uses the newer one. Live probe: "Alex works at Acme" (60 days old) vs "Alex works at Globex"; "does Alex work at Acme" ranks Acme [1] — old prompt "Yes, Acme" 3/3, new prompt "Globex" 3/3 | M6 | ⬜ |
| 6 | Before going public: rewrite the author of commits `128417c` and `8252698` to the GitHub no-reply address | `main` (force push) | ⬜ |

---

## 2. Detailed plan

### M0 — Design and setup ✅
| Task | Status |
|---|---|
| Define use case and scope (personal memory, local-first, open source) | ✅ |
| Choose the stack: Java 21 / Spring Boot / Spring AI / Postgres + pgvector / Ollama | ✅ |
| Security design (Tink, Argon2id, per-user key, KMS later) | ✅ |
| Set v1 scope (extraction, contradictions, web UI and CLI included) | ✅ |
| Name: **PersonalAI**, with the agent name configurable | ✅ |
| Create `docs/DESIGN.md` and `docs/PLAN.md` | ✅ |

### M1 — Foundation (Weekend 1: Jan 2–3)
| # | Task | Done when | Status |
|---|---|---|---|
| 1.1 | Maven multi-module project (`core`, `storage`, `models`, `api`; `cli` added in M4) | `./mvnw verify` passes | ✅ |
| 1.2 | `compose.yaml` (repo root): pgvector/pg16, Ollama, app + `Dockerfile` | `docker compose up` is healthy | ✅ Verified on macOS (recall score 0.71) |
| 1.3 | Flyway V1: `users`, `settings`, `memories` (with `valid_from`, `valid_to`, `superseded_by`, `status`), `sources`, `entities`, `memory_entities`, `audit_log`, HNSW and GIN indexes | Migration applies cleanly | ✅ |
| 1.4 | `personalai.agent.*` config properties class (name, persona, greeting) | Changing `PERSONALAI_AGENT_NAME` changes the greeting | ✅ |
| 1.5 | Embedding adapter (Spring AI + Ollama `nomic-embed-text`) | A vector is stored for a test memory | ✅ |
| 1.6 | `POST /api/memories`, `GET /api/recall` (vector search only), `GET /api/agent` | Returns the memory just saved | ✅ |
| 1.7 | Testcontainers integration test setup + GitHub Actions CI | CI-ready test passes locally | ✅ |

### M2 — MCP and security (Weekend 2: Jan 9–10) ✅
| # | Task | Done when | Status |
|---|---|---|---|
| 2.1 | Spring AI MCP server (streamable HTTP at `/mcp`; stdio clients via `mcp-remote`) with `remember`, `recall`, `list`, **behind `personalai.mcp.enabled` (default `false`)** | Off by default: no MCP endpoint exists. With `PERSONALAI_MCP_ENABLED=true`, Claude Desktop lists and calls the tools | ✅ |
| 2.2 | Tink AEAD wrapper; per-user key generation | `content_enc` stores only encrypted text (test) | ✅ |
| 2.3 | Argon2id passphrase → key wrapping; `POST /api/vault/setup|unlock|lock`; in-memory key with idle timeout | Locked store rejects reads; unlock allows them | ✅ |
| 2.4 | Full-text column plus **hybrid ranking** (vector + keyword + recency, RRF) | Hybrid beats vector-only on 10 sample queries | ✅ Keyword rescue covered by `MemoryApiTest`; the 10-query comparison moves to the M6 eval set |
| 2.5 | README: privacy modes + how to opt in to MCP and connect Claude Desktop | A fresh user understands what leaves the machine and can connect in under 5 minutes | ✅ |

### M3 — Intelligence (Weekend 3: Jan 16–17)
| # | Task | Done when | Status |
|---|---|---|---|
| 3.1 | Extraction prompt and JSON schema; structured output parsing with retries | 10 sample chats produce valid facts | ✅ |
| 3.2 | Similarity lookup and classification: NEW / DUPLICATE / UPDATE / CONTRADICTION | Classifier test suite passes ≥ 80% | ✅ |
| 3.3 | Supersede logic (`valid_to`, `superseded_by`) and history query | "Moved to Hillcrest" supersedes the Lakeview address | ✅ |
| 3.4 | Review queue (`pending_review` below 0.70 confidence) | Low-confidence facts aren't active until approved | ✅ `GET /api/review`, approve, reject; low-confidence supersede waits for approval. Edit-then-approve and audit entries not yet |
| 3.5 | MCP `ingest` tool plus `POST /api/ingest` | Pasted chat returns an added/merged/superseded summary | ⬜ |
| 3.6 | Configurable extraction model (local or hosted; local by default) | Switching via env var works | ✅ |
| 3.7 | `GET /api/ask?q=`: recall, then the local Ollama chat model writes an answer from those memories only, with citations | "Where does Sam go to school?" → "Sam goes to Maple Grove Middle School [memory id]"; nothing leaves the machine | ✅ |

### M4 — CLI and governance (Weekend 4: Jan 23–24)
| # | Task | Done when | Status |
|---|---|---|---|
| 4.1 | Picocli commands: `unlock`, `remember`, `recall`, `ingest`, `list`, `review`, `forget`, `export` | All commands work against the local server | ⬜ |
| 4.2 | `personalai alias install`: adds a command named after `agent.name` | `iyal recall "..."` works | ⬜ |
| 4.3 | `forget` (by id; by query with preview and confirm); MCP `forget` | Row and embedding removed, audited | ⬜ |
| 4.4 | `export` to JSON + Markdown, including history | Round-trip export matches the DB | ⬜ |
| 4.5 | Audit log on every read, write, forget and decrypt | Audit entries appear for each call | ⬜ |
| 4.6 | GraalVM native build for the CLI | Single binary under 100 ms startup | ⬜ |

### M5 — Web UI, part 1 (Weekend 5: Jan 30–31)
| # | Task | Done when | Status |
|---|---|---|---|
| 5.1 | React + Vite + TS app, served by Spring Boot; unlock screen | UI loads at `localhost:8080` | ⬜ |
| 5.2 | `POST /api/chat`: multi-turn chat built on `/api/ask` (M3) | Answers show the memories used as sources | ⬜ |
| 5.3 | **Chat page** showing `{agent.name}` and greeting | Name from config appears in the UI | ⬜ |
| 5.4 | **Memories page**: search, filter, edit, forget | CRUD works end to end | ⬜ |

### M6 — Web UI part 2 and release (Weekend 6: Feb 6–7)
| # | Task | Done when | Status |
|---|---|---|---|
| 6.1 | **Review page** (approve or reject) | Pending facts become active or rejected | ⬜ |
| 6.2 | **History page** (superseded timeline, undo) | Undo restores the previous fact | ⬜ |
| 6.3 | **Settings page** (agent name, persona, models, export, passphrase) | Settings saved and applied | ⬜ |
| 6.4 | Eval set: 50 recall Qs + 15 contradiction scenarios; Python runner | Recall@5 ≥ 80%, contradictions ≥ 80% | ⬜ |
| 6.5 | Contract test: same query returns the same results over MCP, REST, CLI and UI | Passes in CI | ⬜ |
| 6.6 | GitHub Actions: build, test, publish image to GHCR | Green pipeline | ⬜ |
| 6.7 | README, CONTRIBUTING, LICENSE (Apache-2.0), screenshots | Docs complete | ⬜ |
| 6.8 | Tag **v0.1.0** | Release published | ⬜ |

---

> **Extraction eval cases to include in M6:** relative dates become absolute in the user's time zone; "moved to X" becomes "lives in X"; no invented relationships (a name with no stated relationship gets none); small talk and questions dropped.

## 3. v0.1.0 release criteria

- [ ] `docker compose up` to first recall in under 5 minutes on a clean Mac
- [ ] Fully local: `/api/ask` "where does Sam go to school?" answered correctly from a stored memory, with no network access beyond localhost
- [ ] Opt-in MCP: with `PERSONALAI_MCP_ENABLED=true`, Claude Desktop remembers and recalls the same fact
- [ ] Default install exposes no MCP endpoint
- [ ] A pasted chat saying "we moved to Hillcrest" supersedes the old address, and History shows the old one
- [ ] Recall@5 ≥ 80% and contradiction accuracy ≥ 80% on the eval set
- [ ] `memories.content_enc` contains no plaintext
- [ ] `forget`, `export` and the audit log work from every interface
- [ ] Changing `PERSONALAI_AGENT_NAME` renames the agent in the UI, CLI alias and prompts

## 4. Pre-launch checklist (before making the repo public)

| Item | Status |
|---|---|
| Check the employment agreement / open-source policy | ⬜ |
| Trademark/name check for "PersonalAI" (Personal.ai exists) | ⬜ |
| Security review of the crypto module | ⬜ |
| Remove any personal data from test fixtures | ⬜ |

## 5. Change log

| Date | Change |
|---|---|
| 2027-01-02 | 3.4 review queue on `m3-review`: `confidence` on `POST /api/memories`, below 0.70 → `pending_review` (out of recall, list, ask); low-confidence supersede waits and leaves the old memory current; `GET /api/review`, approve (`409` if the replaced memory changed meanwhile), reject. V4 adds `supersedes`. History now reports `valid_from` (was `created_at`, wrong for a replacement that waited for review). 95 tests; checked live |
| 2027-01-02 | 2b: `/api/ask` prefers the most recently stored of conflicting memories; prompt dates now use `PERSONALAI_TIME_ZONE` and include the time (were UTC, date only). Live: leading question wrong 3/3 before, right 3/3 after; 84 tests |
| 2027-01-02 | 3.3 validated live: Lakeview → Hillcrest supersede, history shows both, `/api/ask` answers Hillcrest. Found that `/api/ask` picked the older of two current conflicting facts; added 2b (prefer the newest) and eval case 5b. `dev.sh unlock` no longer sends an empty passphrase |
| 2027-01-01 | 3.2 classify merged; packages renamed to `io.personalai`. 3.3 supersede: atomic replace, `POST /api/memories/{id}/supersede`, `GET /api/memories/{id}/history`; 82 tests |
| 2026-12-31 | `/api/extract` merged (3.1): current-state facts, absolute dates in the user's time zone, no guessed relationships. Native Ollama on Mac measured (~2× faster than Docker). Started 3.2 classification on `m3-classify` |
| 2026-12-31 | `/api/ask` merged (3.6, 3.7). Reasoning turned off (`think: false`): warm answers 9.5 s → 0.9 s on CPU. Started 3.1 extraction on `m3-extract` |
| 2026-12-31 | M3 started: default chat model `qwen3:8b` (D2), `/api/ask` on branch `m3-ask`. Repo history reset to one clean commit before going public |
| 2026-12-31 | M2 implemented on branch `m2-mcp-security`: new `security` module (Tink AES-256-GCM, Argon2id), vault setup/unlock/lock with 30-min idle lock and migration of plaintext rows, hybrid search (RRF + recency tie-break), `GET /api/memories`, opt-in MCP tools. Packages: `core.exception`, `VaultStatus` in `core.model`, `KeyVault` in `core.port`. Fixed KDF parameter parsing after jsonb reordered keys |
| 2026-12-31 | M1 merged (PR #1). Decided: fully local by default, MCP opt-in (`personalai.mcp.enabled=false`). Moved `/api/ask` (local answers) from M5 into M3 |
| 2026-12-31 | M1 implemented on branch `m1-foundation`: 15 tests passing (6 core, 2 storage, 7 API against Postgres + pgvector). Stack pinned to Spring Boot 4.2.1 + Spring AI 2.1.1. Compose file moved to repo root for one-command start |
| 2026-12-31 | DESIGN.md: added interaction block diagram, ER diagram with `settings` and `memory_entities`, and sequence diagrams for unlock, recall/chat, review queue, forget/export |
| 2026-12-31 | Plan created; M0 complete. v1 scope expanded to include extraction, contradiction handling, web UI and CLI |
