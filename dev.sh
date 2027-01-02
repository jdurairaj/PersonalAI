#!/usr/bin/env bash
# Developer shortcuts. Steps run in the order given and stop at the first failure.
#
#   ./dev.sh verify up hc unlock
#   ./dev.sh up hc
#   ./dev.sh ask "where does Sam go to school"
#   ./dev.sh -v verify          # show full output while it runs
#   ./dev.sh log verify         # show the saved output of the last 'verify'
#
# Steps:
#   verify          ./mvnw verify (all tests)
#   up              rebuild and (re)start the app; skips the Ollama container when .env points at native Ollama
#   hc              wait until the app reports healthy (up to 5 minutes)
#   unlock          unlock the vault. Passphrase from $PERSONALAI_PASSPHRASE or .env, otherwise asked (hidden)
#   lock | vault    lock the vault | show its status
#   ask "q"         GET /api/ask
#   extract "text"  POST /api/extract
#   logs            recent errors from the app container
#   log <step>      saved output of the last run of <step> (verify, up, hc)
#   down            stop everything
#
# Output of each step is saved in .dev-logs/<step>.log. -v (or DEV_VERBOSE=1) prints it live instead.
set -uo pipefail
cd "$(dirname "$0")"

# ---- settings -------------------------------------------------------------------------------
# Optional local settings. .env is git-ignored; only these keys are read from it.
env_value() { [[ -f .env ]] && sed -n "s/^$1=//p" .env | tail -1 | sed -e "s/^[\"']//" -e "s/[\"']\$//"; }
: "${PERSONALAI_PASSPHRASE:=$(env_value PERSONALAI_PASSPHRASE)}"
: "${PERSONALAI_URL:=$(env_value PERSONALAI_URL)}"
BASE="${PERSONALAI_URL:-http://localhost:8080}"
LOGS=.dev-logs
VERBOSE="${DEV_VERBOSE:-0}"
mkdir -p "$LOGS"

# ---- output ---------------------------------------------------------------------------------
if [[ -t 1 ]]; then
  GREEN=$'\e[32m'; RED=$'\e[31m'; DIM=$'\e[2m'; BOLD=$'\e[1m'; RESET=$'\e[0m'; TTY=1
else
  GREEN=""; RED=""; DIM=""; BOLD=""; RESET=""; TTY=0
fi
FRAMES=(⠋ ⠙ ⠹ ⠸ ⠼ ⠴ ⠦ ⠧ ⠇ ⠏)
TOTAL_START=$SECONDS

ok()   { printf '%s✓%s %-34s %s%ss%s\n' "$GREEN" "$RESET" "$1" "$DIM" "$2" "$RESET"; }
fail() { printf '%s✗%s %-34s %s%ss%s\n' "$RED" "$RESET" "$1" "$DIM" "$2" "$RESET" >&2; }

# run <label> <logname> <command...>: spinner while it runs, ✓/✗ after; output to .dev-logs/<logname>.log
run() {
  local label=$1 name=$2; shift 2
  local log="$LOGS/$name.log" start=$SECONDS rc
  if [[ $VERBOSE == 1 ]]; then
    printf '%s▶ %s%s\n' "$BOLD" "$label" "$RESET"
    "$@" 2>&1 | tee "$log"; rc=${PIPESTATUS[0]}
  else
    "$@" >"$log" 2>&1 &
    local pid=$! i=0
    if [[ $TTY == 1 ]]; then
      while kill -0 "$pid" 2>/dev/null; do
        printf '\r%s %s %s%ss%s ' "${FRAMES[i++ % ${#FRAMES[@]}]}" "$label" "$DIM" "$((SECONDS - start))" "$RESET"
        sleep 0.1
      done
      printf '\r\e[2K'
    fi
    wait "$pid"; rc=$?
  fi
  if (( rc == 0 )); then
    ok "$label" "$((SECONDS - start))"
  else
    fail "$label" "$((SECONDS - start))"
    if [[ $VERBOSE != 1 ]]; then
      printf '%s── last lines of %s ──%s\n' "$DIM" "$log" "$RESET" >&2
      tail -25 "$log" >&2
      printf '%s── full output: ./dev.sh log %s ──%s\n' "$DIM" "$name" "$RESET" >&2
    fi
    exit "$rc"
  fi
}

# ---- helpers --------------------------------------------------------------------------------
uses_native_ollama() { [[ -f .env ]] && grep -q '^OLLAMA_BASE_URL=.*host.docker.internal' .env; }
json() { python3 -c 'import json,sys; print(json.dumps({sys.argv[1]: sys.argv[2]}))' "$1" "$2"; }
pretty() { python3 -c 'import json,sys
raw = sys.stdin.read()
try: print(json.dumps(json.loads(raw), indent=2, ensure_ascii=False))
except ValueError: print(raw)'; }

# http <method> <path> [body]: saves the body to $LOGS/http.body, fails on HTTP >= 400
http() {
  local code
  code=$(curl -s -o "$LOGS/http.body" -w '%{http_code}' -X "$1" "$BASE$2" -H 'Content-Type: application/json' ${3:+-d "$3"}) || return 1
  echo "HTTP $code"
  (( code < 400 ))
}
# api <label> <method> <path> [body]: spinner, then the pretty-printed response
api() {
  local label=$1; shift
  run "$label" http http "$@"
  pretty < "$LOGS/http.body"
}
wait_healthy() {
  for _ in $(seq 1 150); do
    curl -s "$BASE/actuator/health" | grep -q '"UP"' && { echo "healthy"; return 0; }
    sleep 2
  done
  echo "not healthy after 5 minutes; try ./dev.sh logs"; return 1
}
need_value() { [[ -n "${2:-}" ]] || { echo "${RED}✗${RESET} '$1' needs a value in quotes, e.g. ./dev.sh $1 \"...\"" >&2; exit 2; }; }

# ---- steps ----------------------------------------------------------------------------------
args=()
for a in "$@"; do [[ $a == -v || $a == --verbose ]] && VERBOSE=1 || args+=("$a"); done
set -- ${args[@]+"${args[@]}"}
[[ $# -gt 0 ]] || { sed -n '2,25p' "$0" | sed 's/^# \{0,1\}//'; exit 0; }

while [[ $# -gt 0 ]]; do
  case "$1" in
    verify) run "verify  (mvnw verify)" verify ./mvnw -B verify; shift ;;
    up)
      if uses_native_ollama; then
        run "up      (build + start, native Ollama)" up docker compose up --build -d --no-deps app
      else
        run "up      (build + start)" up docker compose up --build -d
      fi
      shift ;;
    hc) run "hc      (waiting for healthy)" hc wait_healthy; shift ;;
    unlock)
      pass="$PERSONALAI_PASSPHRASE"
      if [[ -z "$pass" ]]; then
        if [[ ! -t 0 ]]; then
          fail "unlock" 0
          echo "set PERSONALAI_PASSPHRASE in .env or the environment, or run ./dev.sh unlock in a terminal" >&2
          exit 1
        fi
        read -rsp "Passphrase: " pass; echo
        if [[ -z "$pass" ]]; then
          fail "unlock" 0
          echo "the passphrase can't be empty" >&2
          exit 1
        fi
      fi
      body=$(json passphrase "$pass"); unset pass
      run "unlock" http http POST /api/vault/unlock "$body"; unset body; shift ;;
    lock)  run "lock" http http POST /api/vault/lock; shift ;;
    vault) api "vault" GET /api/vault; shift ;;
    ask)
      need_value "$@"
      q=$(python3 -c 'import urllib.parse,sys; print(urllib.parse.quote(sys.argv[1]))' "$2")
      api "ask" GET "/api/ask?q=$q"; shift 2 ;;
    extract)  need_value "$@"; api "extract" POST /api/extract "$(json text "$2")"; shift 2 ;;
    logs)
      docker compose logs app --no-log-prefix --since 30m | grep -E "ERROR|WARN|Exception|Caused by" | tail -20 \
        || echo "no errors in the last 30 minutes"
      shift ;;
    log)
      need_value "$@"
      [[ -f "$LOGS/$2.log" ]] && cat "$LOGS/$2.log" || { echo "no saved output for '$2'" >&2; exit 2; }
      shift 2 ;;
    down) run "down" down docker compose down; shift ;;
    *) echo "${RED}✗${RESET} unknown step '$1' (run ./dev.sh for the list)" >&2; exit 2 ;;
  esac
done
(( SECONDS - TOTAL_START > 0 )) && printf '%sdone in %ss%s\n' "$DIM" "$((SECONDS - TOTAL_START))" "$RESET"
exit 0
