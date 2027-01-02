# PersonalAI

An open-source personal AI that remembers things for you. It's **fully local by default**, has a web UI, a CLI and a REST API, and can optionally connect to Claude and other MCP apps.

> **Status: M2 (MCP and security) complete; M3 next.** Memories are encrypted with a passphrase only you know, recall uses hybrid search, and AI apps can connect over MCP if you opt in.
> See [docs/DESIGN.md](docs/DESIGN.md) and [docs/PLAN.md](docs/PLAN.md).

## Highlights
- **Remembers and recalls** facts, preferences, events and notes, with sources
- **Learns from conversations**: automatic fact extraction plus a review queue *(M3)*
- **Stays current**: detects contradictions, replaces old facts and keeps their history *(M3)*
- **Encrypted per record** (AES-256-GCM) with a key unlocked by your passphrase
- **Same stack locally and in the cloud**: Postgres + pgvector, Ollama or any model API
- **Your assistant, your name**: set `PERSONALAI_AGENT_NAME` and call it whatever you like

## Privacy: fully local by default

Out of the box, everything runs on your machine. Postgres stores your memories, and Ollama creates embeddings (and, from M3, writes answers). No memory content leaves your computer.

Some integrations are **opt-in** because they can send memories to another service:

| Mode | How to turn on | What leaves your machine |
|---|---|---|
| **Fully local** (default) | Nothing to do | Nothing |
| **MCP** for Claude Desktop, Cursor and other AI apps | `PERSONALAI_MCP_ENABLED=true` | Memories the app recalls become part of that chat, which may be processed in the app's cloud |
| **Hosted models** for OpenAI or Anthropic *(M3+)* | Set a provider and API key | Text sent to that provider |

## Prerequisites (macOS)

| Tool | Why | Install |
|---|---|---|
| **Docker Desktop** | Runs the stack and the integration tests (Testcontainers) | [docker.com](https://www.docker.com/products/docker-desktop/) or `brew install --cask docker` |
| **Java 21** | Build and run from source (not needed for `docker compose`) | `brew install openjdk@21` |
| **Git** | Clone the repo | `xcode-select --install` |

### First-time Docker Desktop setup

1. **Open Docker Desktop once** after installing. The app installs the `docker` command the first time it runs.
   ```bash
   open -a Docker
   ```
   Accept the license, allow the helper or CLI tools if asked, and wait until the menu-bar whale shows **Docker Desktop is running**.
2. **Open a new Terminal tab** so the updated `PATH` is picked up, then check:
   ```bash
   docker info >/dev/null && echo "Docker OK" || echo "Docker not running"
   ```
3. **If you get `zsh: command not found: docker`**, Docker Desktop put the CLI in your home folder. Add it to your `PATH`:
   ```bash
   ls ~/.docker/bin/docker && echo 'export PATH="$HOME/.docker/bin:$PATH"' >> ~/.zshrc
   source ~/.zshrc
   ```
   If `~/.docker/bin/docker` doesn't exist, check that `/Applications/Docker.app` exists. If it doesn't, re-run the installer and drag Docker into Applications.

### Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `zsh: command not found: docker` | Docker Desktop never opened, or its CLI isn't on `PATH` | Steps 1–3 above |
| Tests fail with `Could not find a valid Docker environment` | Docker isn't running, so Testcontainers can't start Postgres | Start Docker Desktop and wait for "running", then re-run |
| Tests fail with `Could not find unix domain socket ... /var/run/docker.sock` | A non-default Docker engine (Colima, OrbStack, Rancher) | `docker context ls`, then set `DOCKER_HOST` to that engine's socket. For Colima also set `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` |
| `/api/ask` is slow or the app restarts while loading `qwen3:8b` | Docker Desktop has too little memory | Give it at least 8 GB, or set `PERSONALAI_CHAT_MODEL=qwen3:4b` |
| `503 Model provider unavailable` from the API | Ollama isn't reachable | With `docker compose` it starts for you. Otherwise run Ollama and check `OLLAMA_BASE_URL` |
| `zsh: no such file or directory: pgvector/pgvector:pg16` | That's a Docker image name, not a command | Nothing to do. Tests and compose pull it automatically |

## Quick start

Requires Docker (see above).

```bash
git clone https://github.com/jdurairaj/PersonalAI.git
cd PersonalAI
docker compose up --build
```

The first start downloads two models into the Ollama volume: `nomic-embed-text` for search (~270 MB) and `qwen3:8b` for answers (~5 GB). The app waits for both, so the first start can take a few minutes. Give Docker Desktop at least 8 GB of memory (**Settings → Resources**).

```bash
# One-time: set your passphrase (12+ characters). It is never stored; forget it and the data can't be recovered
curl -X POST localhost:8080/api/vault/setup -H 'Content-Type: application/json' \
  -d '{"passphrase": "correct horse battery staple"}'

# Remember something
curl -X POST localhost:8080/api/memories \
  -H 'Content-Type: application/json' \
  -d '{"text": "Sam goes to Maple Grove Middle School", "type": "fact", "tags": ["family"]}'

# Recall it
curl 'localhost:8080/api/recall?q=where%20does%20Sam%20go%20to%20school&k=3'

# Ask in plain English; the local model answers from your memories only and cites them
curl 'localhost:8080/api/ask?q=where%20does%20Sam%20go%20to%20school'

# Find the facts in a pasted chat (preview; nothing is saved)
curl -X POST localhost:8080/api/extract -H 'Content-Type: application/json' \
  -d '{"text": "We moved to Hillcrest last month. Sam started violin on Tuesdays. What should I cook?"}'

# Who am I talking to?
curl localhost:8080/api/agent
```

The vault locks after 30 minutes without use (`PERSONALAI_IDLE_TIMEOUT`) and whenever the app restarts. Unlock it again with:

```bash
curl -X POST localhost:8080/api/vault/unlock -H 'Content-Type: application/json' \
  -d '{"passphrase": "correct horse battery staple"}'
```

### Faster answers on a Mac

Docker on macOS can't use the Apple GPU, so the Ollama container runs on the CPU. Run Ollama natively instead and point the app at it. Measured on an M1 Pro (32 GB), `qwen3:8b`:

| | Ollama in Docker (CPU) | Native Ollama (GPU) |
|---|---|---|
| `/api/extract`, warm | ~12 s | ~5.6 s (`qwen3:4b`: ~3.7 s) |
| Prompt processing | ~24 tokens/s | ~104 tokens/s |

One-time setup:

```bash
brew install --cask ollama                      # or the app from ollama.com; it starts at login
docker compose stop ollama                      # free port 11434 for the Mac app
launchctl setenv OLLAMA_KEEP_ALIVE 30m          # keep models loaded between questions
launchctl setenv OLLAMA_CONTEXT_LENGTH 8192     # plenty for our prompts; the 32K default uses ~4 GB more
killall Ollama; open -a Ollama
echo "OLLAMA_BASE_URL=http://host.docker.internal:11434" >> .env
docker compose up -d --no-deps app              # --no-deps skips the Ollama container
```

The first start downloads the models into `~/.ollama` (or run `ollama pull qwen3:8b && ollama pull nomic-embed-text` to watch progress). `ollama ps` should show `100% GPU`. To go back to Docker, remove the `OLLAMA_BASE_URL` line from `.env` and run `docker compose up -d`. Memory content stays on your machine either way.

## Connect Claude Desktop (opt-in)

MCP is **off** by default: the `/mcp` endpoint doesn't exist until you turn it on. Once on, anything Claude recalls from PersonalAI becomes part of that chat and may be processed in Anthropic's cloud.

1. Start with MCP on: `PERSONALAI_MCP_ENABLED=true docker compose up`. The log shows a warning that MCP is on.
2. Unlock the vault (above). The tools answer "vault is locked" until you do.
3. In Claude Desktop, open **Settings → Developer → Edit Config** and add:

   ```json
   {
     "mcpServers": {
       "personalai": {
         "command": "npx",
         "args": ["-y", "mcp-remote", "http://localhost:8080/mcp"]
       }
     }
   }
   ```
   `mcp-remote` needs Node.js. It bridges Claude Desktop's stdio to PersonalAI's streamable HTTP endpoint.
4. Restart Claude Desktop. The `remember`, `recall` and `list` tools appear under **personalai**.

Any MCP client that supports streamable HTTP can connect to `http://localhost:8080/mcp` directly. The server listens on localhost only.

## API

| Method | Path | Body / params | Returns |
|---|---|---|---|
| `POST` | `/api/memories` | `{"text", "type"?: fact\|preference\|event\|note, "tags"?: [], "confidence"?: 0–1}` | `201` + the stored memory. Below the review threshold (0.70) it is stored as `pending_review` and stays out of recall, list and answers until approved |
| `GET` | `/api/recall` | `q` (required), `k` (1–50, default 8) | Best matches first. `score` is hybrid relevance from 0 to 1 (vector + keyword + recency) and sets the order; `similarity` is raw cosine similarity |
| `GET` | `/api/memories` | `type`?, `tag`?, `limit` (1–50, default 20) | Newest memories first |
| `POST` | `/api/memories/{id}/supersede` | `{"text", "type"?, "tags"?, "confidence"?}` | `201` + the new version. The old one drops out of recall, list and answers but stays in its history; type and tags carry over unless given. Below the review threshold the new version waits as `pending_review` and the old one stays current until it is approved. `404` if the memory isn't current |
| `GET` | `/api/memories/{id}/history` | — | Every version, oldest first, with `validFrom`, `validTo` and `supersededBy`. Any version's id works |
| `GET` | `/api/review` | `limit` (1–50, default 20) | Memories waiting for review, oldest first: `{"pending": [{"memory", "supersedes"?}]}`. `supersedes` is the current memory a pending replacement would replace |
| `POST` | `/api/review/{id}/approve` | — | `200` + the now active memory; a pending replacement supersedes the memory it replaces. `404` if it isn't pending, `409` if the memory it would replace is no longer current |
| `POST` | `/api/review/{id}/reject` | — | `200` + the memory, now `rejected`; it never enters recall. `404` if it isn't pending |
| `GET` | `/api/ask` | `q` (required), `k` (1–20, default 5) | An answer written by the local chat model from your memories only, citing them as `[1]`, plus the cited `sources`. When memories conflict, the most recently stored one wins. "I don't know that yet." when nothing matches |
| `POST` | `/api/extract` | `{"text"}` (up to 20,000 chars), e.g. a pasted chat | Durable facts found by the local model: `[{"text", "type", "confidence"}]`. **Preview only, nothing is stored** |
| `POST` | `/api/classify` | `{"text"}` | Each extracted fact with a verdict against your stored memories: `NEW`, `DUPLICATE`, `UPDATE` or `CONTRADICTION`, plus the `related` memory and a `reason`. Needs the vault unlocked. **Preview only, nothing is stored** |
| `GET` | `/api/vault` | — | `NOT_INITIALIZED`, `LOCKED` or `UNLOCKED`, plus the idle timeout |
| `POST` | `/api/vault/setup` | `{"passphrase"}` (12+ chars) | `201`; encrypts any memories stored before encryption existed |
| `POST` | `/api/vault/unlock` | `{"passphrase"}` | `200`, or `401` for a wrong passphrase |
| `POST` | `/api/vault/lock` | — | `200`; the key is dropped from memory |
| `GET` | `/api/agent` | — | Agent name, wake words, persona, greeting |
| `GET` | `/actuator/health` | — | Health |

Errors use RFC 9457 problem JSON: `400` invalid input, `401` wrong passphrase, `404` memory not found or no longer current, `409` vault not set up (or already set up), `423` vault locked, `502` the model's output was unusable twice, `503` model provider unreachable.

## Configuration

| Variable | Default | Purpose |
|---|---|---|
| `PERSONALAI_AGENT_NAME` | `Iyal` | What you call your assistant |
| `PERSONALAI_WAKE_WORDS` | — | Comma-separated aliases |
| `PERSONALAI_AGENT_PERSONA` | `concise, warm, precise` | Persona used in prompts |
| `PERSONALAI_DB_URL` | `jdbc:postgresql://localhost:5432/personalai` | Postgres + pgvector |
| `PERSONALAI_DB_USER` / `_PASSWORD` | `personalai` | Database credentials |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Model provider |
| `PERSONALAI_EMBEDDING_MODEL` | `nomic-embed-text` | Embedding model |
| `PERSONALAI_REVIEW_THRESHOLD` | `0.70` | Memories with a lower confidence wait in `/api/review` (`0` turns review off) |
| `PERSONALAI_CHAT_MODEL` | `qwen3:8b` | Local chat model for `/api/ask` (any Ollama chat model; `qwen3:4b` is lighter) |
| `PERSONALAI_CHAT_PROVIDER` | `ollama` | `none` turns answers off (`/api/ask` returns `503`) |
| `PERSONALAI_TIME_ZONE` | `UTC` | Your time zone (e.g. `America/Los_Angeles`). Extraction turns "last month" into a real date, so this decides what "today" is |
| `OLLAMA_KEEP_ALIVE` | `30m` | How long Ollama keeps models loaded. The first question after a load takes 10–30 s; later ones are faster |
| `PERSONALAI_EMBEDDING_DIMENSIONS` | `768` | Must match the model. Fixed when the database is first created |
| `PERSONALAI_SECURITY_MODE` | `standard` | `strict` skips the plaintext full-text index |
| `PERSONALAI_BIND_ADDRESS` | `127.0.0.1` | The server only listens on localhost by default |
| `PERSONALAI_IDLE_TIMEOUT` | `30m` | Lock the vault after this long without use |
| `PERSONALAI_MCP_ENABLED` | `false` | Opt in to the MCP server at `/mcp` |

## Development

`./dev.sh` runs common steps in order and stops at the first failure:

```bash
./dev.sh verify up hc unlock          # test, rebuild, wait until healthy, unlock
./dev.sh ask "where does Sam go to school"
./dev.sh -v verify                    # show full output live
./dev.sh log verify                   # output of the last 'verify'
./dev.sh                              # list every step
```

Each step shows a spinner and then ✓ or ✗ with its time. Output is saved in `.dev-logs/` (git-ignored); on failure the last lines are printed.

`unlock` reads `PERSONALAI_PASSPHRASE` from the environment or `.env` (git-ignored, plain text), otherwise asks (hidden). `up` skips the Ollama container when `.env` points at native Ollama.

Requires Java 21. Tests start Postgres + pgvector with Testcontainers (needs Docker running) and use a fake embedding model, so Ollama isn't needed.

```bash
./mvnw verify      # expect 44 tests to pass; the first run pulls pgvector/pgvector:pg16
```

To run the tests against an existing database instead of Docker:

```bash
PERSONALAI_TEST_DB_URL=jdbc:postgresql://localhost:5432/personalai_test ./mvnw verify
```

Run the app against a local Postgres and Ollama:

```bash
./mvnw -pl api -am spring-boot:run
```

### Modules

| Module | Package | Contents |
|---|---|---|
| `core` | `core.model` | Domain model: `Memory`, `MemoryType`, `MemoryStatus`, `RecalledMemory`, `VaultStatus` |
| | `core.service` | `MemoryService` (remember, recall, list), `AskService` (answers with citations), `ExtractionService` (facts from text), `ClassificationService` (new, duplicate, update or contradiction), `VaultService`, `HybridRanker` |
| | `core.port` | Interfaces the core depends on: `MemoryRepository`, `UserKeyRepository`, `Embedder`, `LanguageModel`, `FactExtractor`, `FactJudge`, `ContentCipher`, `KeyVault` |
| | `core.exception` | Vault errors: locked, not set up, already set up, wrong passphrase |
| `security` | `security` | `TinkKeyVault` (AES-256-GCM via Tink) and `Argon2Kdf` (Bouncy Castle) |
| `storage` | `storage` | Postgres + pgvector repositories for memories and keys; Flyway migrations in `db/migration` |
| `models` | `models` | Spring AI adapters for embeddings and chat |
| `api` | `api.dto` | Request and response records: `RememberRequest`, `MemoryResponse`, `RecallResponse`, `MemoryListResponse`, `PassphraseRequest`, `VaultResponse`, `AgentResponse` |
| | `api.web` | REST controllers and error handling |
| | `api.config` | `PersonalAiProperties` (`personalai.*`), bean wiring and the startup privacy notice |
| | `api.mcp` | MCP tools (`remember`, `recall`, `list`), loaded only when MCP is enabled |

`core` has no framework dependencies, and `security` depends only on `core`, Tink and Bouncy Castle. All packages are under `io.personalai`.

## Stack
Java 21 · Spring Boot 4.2 · Spring AI 2.1 (incl. MCP server) · PostgreSQL 16 + pgvector · Flyway · Ollama · Google Tink · Bouncy Castle · Testcontainers

## License
[Apache-2.0](LICENSE)
