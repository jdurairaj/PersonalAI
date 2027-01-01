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
| `503 Model provider unavailable` from the API | Ollama isn't reachable | With `docker compose` it starts for you. Otherwise run Ollama and check `OLLAMA_BASE_URL` |
| `zsh: no such file or directory: pgvector/pgvector:pg16` | That's a Docker image name, not a command | Nothing to do. Tests and compose pull it automatically |

## Quick start

Requires Docker (see above).

```bash
git clone https://github.com/jdurairaj/PersonalAI.git
cd PersonalAI
docker compose up --build
```

The first start downloads the `nomic-embed-text` embedding model (~270 MB) into the Ollama volume.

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

# Who am I talking to?
curl localhost:8080/api/agent
```

The vault locks after 30 minutes without use (`PERSONALAI_IDLE_TIMEOUT`) and whenever the app restarts. Unlock it again with:

```bash
curl -X POST localhost:8080/api/vault/unlock -H 'Content-Type: application/json' \
  -d '{"passphrase": "correct horse battery staple"}'
```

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
| `POST` | `/api/memories` | `{"text", "type"?: fact\|preference\|event\|note, "tags"?: []}` | `201` + the stored memory |
| `GET` | `/api/recall` | `q` (required), `k` (1–50, default 8) | Best matches first. `score` is hybrid relevance from 0 to 1 (vector + keyword + recency) and sets the order; `similarity` is raw cosine similarity |
| `GET` | `/api/memories` | `type`?, `tag`?, `limit` (1–50, default 20) | Newest memories first |
| `GET` | `/api/vault` | — | `NOT_INITIALIZED`, `LOCKED` or `UNLOCKED`, plus the idle timeout |
| `POST` | `/api/vault/setup` | `{"passphrase"}` (12+ chars) | `201`; encrypts any memories stored before encryption existed |
| `POST` | `/api/vault/unlock` | `{"passphrase"}` | `200`, or `401` for a wrong passphrase |
| `POST` | `/api/vault/lock` | — | `200`; the key is dropped from memory |
| `GET` | `/api/agent` | — | Agent name, wake words, persona, greeting |
| `GET` | `/actuator/health` | — | Health |

Errors use RFC 9457 problem JSON: `400` invalid input, `401` wrong passphrase, `409` vault not set up (or already set up), `423` vault locked, `503` model provider unreachable.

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
| `PERSONALAI_EMBEDDING_DIMENSIONS` | `768` | Must match the model. Fixed when the database is first created |
| `PERSONALAI_SECURITY_MODE` | `standard` | `strict` skips the plaintext full-text index |
| `PERSONALAI_BIND_ADDRESS` | `127.0.0.1` | The server only listens on localhost by default |
| `PERSONALAI_IDLE_TIMEOUT` | `30m` | Lock the vault after this long without use |
| `PERSONALAI_MCP_ENABLED` | `false` | Opt in to the MCP server at `/mcp` |

## Development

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
| | `core.service` | `MemoryService` (remember, recall, list), `VaultService`, `HybridRanker` |
| | `core.port` | Interfaces the core depends on: `MemoryRepository`, `UserKeyRepository`, `Embedder`, `ContentCipher`, `KeyVault` |
| | `core.exception` | Vault errors: locked, not set up, already set up, wrong passphrase |
| `security` | `security` | `TinkKeyVault` (AES-256-GCM via Tink) and `Argon2Kdf` (Bouncy Castle) |
| `storage` | `storage` | Postgres + pgvector repositories for memories and keys; Flyway migrations in `db/migration` |
| `models` | `models` | Spring AI adapters (embeddings now, chat later) |
| `api` | `api.dto` | Request and response records: `RememberRequest`, `MemoryResponse`, `RecallResponse`, `MemoryListResponse`, `PassphraseRequest`, `VaultResponse`, `AgentResponse` |
| | `api.web` | REST controllers and error handling |
| | `api.config` | `PersonalAiProperties` (`personalai.*`), bean wiring and the startup privacy notice |
| | `api.mcp` | MCP tools (`remember`, `recall`, `list`), loaded only when MCP is enabled |

`core` has no framework dependencies, and `security` depends only on `core`, Tink and Bouncy Castle. All packages are under `io.github.jdurairaj.personalai`.

## Stack
Java 21 · Spring Boot 4.2 · Spring AI 2.1 (incl. MCP server) · PostgreSQL 16 + pgvector · Flyway · Ollama · Google Tink · Bouncy Castle · Testcontainers

## License
[Apache-2.0](LICENSE)
