#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
source scripts/openmp.sh

if [[ ! -x .venv/bin/python ]]; then
  echo "Missing .venv. Run: python3 -m venv .venv && .venv/bin/pip install -r backend/requirements.txt -r ml/requirements.txt"
  exit 1
fi

export MPLCONFIGDIR="${MPLCONFIGDIR:-$ROOT/.cache/matplotlib}"
export XDG_CACHE_HOME="${XDG_CACHE_HOME:-$ROOT/.cache}"
mkdir -p "$MPLCONFIGDIR"

if [[ ! -f ml/artifacts/selected_model.joblib ]]; then
  echo "Run scripts/train.sh before startup."
  exit 1
fi

if [[ "${DATABASE_URL:-}" == "" ]] && command -v initdb >/dev/null 2>&1; then
  "$ROOT/scripts/setup-postgres.sh"
fi

export DATABASE_URL="${DATABASE_URL:-postgresql+psycopg://agentguard@127.0.0.1:55432/agentguard}"
export PYTHONPATH="$ROOT/backend:$ROOT"
export AGENTGUARD_DEMO="${AGENTGUARD_DEMO:-yes}"
# Load private settings only in the API process. A fresh checkout works without .env.
set --
if [[ -f "$ROOT/.env" ]]; then
  set -- --env-file "$ROOT/.env"
fi
nohup env "DYLD_FALLBACK_LIBRARY_PATH=${DYLD_FALLBACK_LIBRARY_PATH:-}" .venv/bin/python -m uvicorn app.main:app "$@" --host 127.0.0.1 --port 8000 > backend/uvicorn.log 2>&1 &
echo $! > backend/uvicorn.pid

for _ in {1..30}; do
  if curl -fsS http://127.0.0.1:8000/health >/dev/null 2>&1; then break; fi
  sleep 1
done

curl -fsS http://127.0.0.1:8000/health | .venv/bin/python -c 'import json,sys; m=json.load(sys.stdin)["model"]; sys.exit(0 if m["available"] else m["message"])'
if [[ -x "$ROOT/.tools/jdk21/Contents/Home/bin/java" ]]; then
  export JAVA_HOME="$ROOT/.tools/jdk21/Contents/Home"
  export PATH="$JAVA_HOME/bin:$PATH"
elif [[ -x /opt/homebrew/opt/openjdk@25/bin/java ]]; then
  export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@25}"
  export PATH="$JAVA_HOME/bin:$PATH"
fi

if [[ -x "$ROOT/.tools/apache-maven/bin/mvn" ]]; then
  MVN="$ROOT/.tools/apache-maven/bin/mvn"
elif command -v mvn >/dev/null 2>&1; then
  MVN="$(command -v mvn)"
else
  echo "FastAPI is running at http://localhost:8000. Maven is unavailable; see README for frontend setup."
  exit 0
fi
unset GROQ_API_KEY JWT_SECRET DATABASE_URL AGENTGUARD_DEMO_PASSWORD
nohup "$MVN" -f frontend/pom.xml spring-boot:run > frontend/frontend.log 2>&1 &
echo $! > frontend/frontend.pid
for _ in {1..90}; do
  kill -0 "$!" || { tail -20 frontend/frontend.log; exit 1; }
  if curl -fsS --max-time 3 http://127.0.0.1:8080/login >/dev/null 2>&1; then
    echo "AgentGuard ready at http://localhost:8080"
    wait
    exit
  fi
  sleep 1
done
tail -20 frontend/frontend.log
exit 1
