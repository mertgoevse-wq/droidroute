#!/usr/bin/env bash
# termux-setup.sh — point the agents running in Termux / proot-Debian at DroidRoute.
#
#   scripts/termux-setup.sh                 # exports for this shell + health check
#   scripts/termux-setup.sh --persist       # also append to ~/.bashrc
#   scripts/termux-setup.sh --port 8787
#
# The port must match the one DroidRoute is actually serving on. It is
# owner-editable in the app (Settings -> Server -> Port, default 8787); if you
# changed it there, pass the same number here, or the agents will keep talking
# to a closed door. The app refuses anything outside 1024-65535, and this script
# refuses the same values for the same reason.
set -euo pipefail

PORT="8787"
PERSIST=0
HOST="127.0.0.1"
MIN_PORT=1024
MAX_PORT=65535

while [ $# -gt 0 ]; do
  case "$1" in
    --persist) PERSIST=1; shift ;;
    --port)    PORT="$2"; shift 2 ;;
    --host)    HOST="$2"; shift 2 ;;
    -h|--help) sed -n '2,15p' "${BASH_SOURCE[0]}"; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

# Same range the app enforces (PortAllocator.MIN_PORT..MAX_PORT). Ports below
# 1024 are reserved by the system and the app cannot bind them either, so
# catching it here saves a confusing health-check failure later.
case "$PORT" in
  ''|*[!0-9]*)
    echo "port must be a number, was: $PORT" >&2
    exit 2
    ;;
esac
if [ "$PORT" -lt "$MIN_PORT" ] || [ "$PORT" -gt "$MAX_PORT" ]; then
  echo "port $PORT is outside the usable range $MIN_PORT-$MAX_PORT." >&2
  echo "ports below $MIN_PORT are reserved by the system." >&2
  echo "pick another port in the app (Settings -> Server -> Port) and pass it with --port." >&2
  exit 2
fi

BASE="http://${HOST}:${PORT}"

cat <<EOF
# DroidRoute — add these to your shell (or re-run with --persist)

export ANTHROPIC_BASE_URL="$BASE"
export ANTHROPIC_API_KEY="\${ANTHROPIC_API_KEY:-droidroute}"
export OPENAI_BASE_URL="$BASE/v1"
export OPENAI_API_KEY="\${OPENAI_API_KEY:-droidroute}"
export DROIDROUTE_PORT="$PORT"

# Claude Code picks up ANTHROPIC_BASE_URL automatically.
# Freebuff / other OpenAI-compatible agents use OPENAI_BASE_URL.
EOF

if [ "$PERSIST" -eq 1 ]; then
  RC="${HOME}/.bashrc"
  touch "$RC"
  if ! grep -q 'ANTHROPIC_BASE_URL="http://127.0.0.1' "$RC" 2>/dev/null; then
    {
      echo ""
      echo "# --- DroidRoute (added $(date -Iseconds)) ---"
      echo "export ANTHROPIC_BASE_URL=\"$BASE\""
      echo "export ANTHROPIC_API_KEY=\"\${ANTHROPIC_API_KEY:-droidroute}\""
      echo "export OPENAI_BASE_URL=\"$BASE/v1\""
      echo "export OPENAI_API_KEY=\"\${OPENAI_API_KEY:-droidroute}\""
    } >> "$RC"
    echo "persisted to $RC"
  else
    echo "$RC already configured — left untouched"
  fi
fi

echo ""
echo "health check:"
if command -v curl >/dev/null 2>&1; then
  if curl -fsS --max-time 5 "$BASE/health" 2>/dev/null; then
    echo ""
    echo "OK: DroidRoute is reachable on $BASE"
  else
    echo "NOT REACHABLE: is the app running and the port $PORT?"
    echo "  start DroidRoute on the phone, then re-run this script."
    echo "  if you changed the port in the app, re-run with --port <that number>."
    exit 1
  fi
else
  echo "curl not installed (pkg install curl) — skipping the health check."
fi
