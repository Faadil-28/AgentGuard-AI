#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
source scripts/openmp.sh
export PYTHONPATH=backend:.
exec .venv/bin/python -m pytest -q backend/tests "$@"
