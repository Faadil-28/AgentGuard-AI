#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
source scripts/openmp.sh
export MPLCONFIGDIR="$ROOT/.cache/matplotlib"
exec .venv/bin/python ml/train.py "$@"
