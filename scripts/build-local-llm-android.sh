#!/usr/bin/env bash
set -euo pipefail
repo="$(cd "$(dirname "$0")/.." && pwd)"
pin=d3146f2b56c2db4711ac8391871c9e529d1946d7
src="$(cd "${1:?Pinned llama.cpp checkout required}" && pwd)"
ndk="$(cd "${2:?Android NDK required}" && pwd)"
test "$(git -C "$src" rev-parse HEAD)" = "$pin"
test -z "$(git -C "$src" status --porcelain --untracked-files=all)"
out="$repo/build/llm-qa"
mkdir -p "$out/native" "$out/jniLibs/arm64-v8a" "$out/assets"
rm -f "$out/assets/llama-revision.txt"
cmake -S "$repo/native/local-llm" -B "$out/native" \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_static \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DLLAMA_SOURCE="$src" \
  -DCMAKE_LIBRARY_OUTPUT_DIRECTORY="$out/jniLibs/arm64-v8a"
cmake --build "$out/native" --target dpcall_llm_qa --parallel 2
readelf="$(find "$ndk/toolchains/llvm/prebuilt" -path '*/bin/llvm-readelf' -print -quit)"
test -x "$readelf"
lib="$out/jniLibs/arm64-v8a/libdpcall_llm_qa.so"
"$(dirname "$readelf")/llvm-strip" --strip-unneeded "$lib"
python3 "$repo/scripts/verify-local-llm-qa.py" --elf "$lib" --readelf "$readelf"
cp "$src/LICENSE" "$out/assets/llama-LICENSE.txt"
sha256sum "$lib" | cut -d ' ' -f1 > "$out/assets/llama-sha256.txt"
printf '%s\n' "$pin" > "$out/assets/llama-revision.txt"
