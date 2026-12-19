# Source before starting Python so dyld can resolve XGBoost on Apple Silicon.
if [[ "$(uname)" == Darwin ]]; then
  for lib in "$ROOT"/.venv/lib/python*/site-packages/sklearn/.dylibs /opt/homebrew/opt/llvm/lib; do
    if [[ -f "$lib/libomp.dylib" ]]; then
      export DYLD_FALLBACK_LIBRARY_PATH="$lib${DYLD_FALLBACK_LIBRARY_PATH:+:$DYLD_FALLBACK_LIBRARY_PATH}"
      break
    fi
  done
fi
export OMP_NUM_THREADS=1 OPENBLAS_NUM_THREADS=1
