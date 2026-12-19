#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
for pid_file in "$ROOT/backend/uvicorn.pid" "$ROOT/frontend/frontend.pid"; do
  if [[ -f "$pid_file" ]]; then
    pid="$(cat "$pid_file")"
    if kill -0 "$pid" 2>/dev/null; then kill "$pid"; fi
    rm -f "$pid_file"
  fi
done
if [[ -f "$ROOT/backend/.postgres/PG_VERSION" ]] && command -v pg_ctl >/dev/null 2>&1; then
  pg_ctl -D "$ROOT/backend/.postgres" stop -m fast 2>/dev/null || true
fi
echo "AgentGuard services stopped."
