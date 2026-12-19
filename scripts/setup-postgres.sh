#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DATA_DIR="$ROOT/backend/.postgres"
PORT="${AGENTGUARD_POSTGRES_PORT:-55432}"
USER_NAME="${AGENTGUARD_POSTGRES_USER:-agentguard}"
DATABASE_NAME="${AGENTGUARD_POSTGRES_DB:-agentguard}"

for required in initdb pg_ctl pg_isready createdb psql; do
  command -v "$required" >/dev/null 2>&1 || {
    echo "Missing PostgreSQL command: $required. Install PostgreSQL 16+ or set DATABASE_URL to an approved existing database." >&2
    exit 1
  }
done

if [[ ! -f "$DATA_DIR/PG_VERSION" ]]; then
  initdb -D "$DATA_DIR" --auth=trust --username="$USER_NAME"
fi
if ! pg_isready -h 127.0.0.1 -p "$PORT" >/dev/null 2>&1; then
  pg_ctl -D "$DATA_DIR" -l "$DATA_DIR/server.log" -o "-p $PORT" start
fi
until pg_isready -h 127.0.0.1 -p "$PORT" >/dev/null 2>&1; do sleep 1; done
if ! psql -h 127.0.0.1 -p "$PORT" -U "$USER_NAME" -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='$DATABASE_NAME'" | grep -q 1; then
  createdb -h 127.0.0.1 -p "$PORT" -U "$USER_NAME" "$DATABASE_NAME"
fi
echo "PostgreSQL ready: postgresql+psycopg://$USER_NAME@127.0.0.1:$PORT/$DATABASE_NAME"
