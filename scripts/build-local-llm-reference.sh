#!/usr/bin/env bash
# Manual Linux/WSL CPU reference build. No downloads or APK packaging.
set -euo pipefail
repo="$(cd "$(dirname "$0")/.." && pwd)"
pin=d3146f2b56c2db4711ac8391871c9e529d1946d7
src="$(cd "${1:?Provide existing llama.cpp checkout}" && pwd)"
test "$(git -C "$src" rev-parse HEAD)" = "$pin"
test -z "$(git -C "$src" status --porcelain --untracked-files=all)"
out="$repo/build/local-llm-reference-$pin"
cmake -S "$repo/native/local-llm" -B "$out" -DCMAKE_BUILD_TYPE=Release \
  -DLLAMA_SOURCE="$src" -DCMAKE_RUNTIME_OUTPUT_DIRECTORY="$out/bin"
cmake --build "$out" --target dpcall_llm_reference --parallel 2
test -x "$out/bin/dpcall_llm_reference"
cp "$src/LICENSE" "$out/llama-LICENSE.txt"
printf '%s\n' "$pin" > "$out/llama-revision.txt"
printf '%s\n' "$out/bin/dpcall_llm_reference"
