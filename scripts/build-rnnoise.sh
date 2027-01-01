#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Build the engine without the default weights. No APK or installable model produced here.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
ndk=${1:?pass NDK 29 root}
bin=$(cd "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin" && pwd)
out="$root/build/rnnoise"
cache=${RNNOISE_CACHE:-"$root/.build/rnnoise"}
mkdir -p "$out/native" "$cache" "$out/assets"
cache=$(cd "$cache" && pwd)
cd "$out/native"

fetch() {
    local file="$cache/$1" hash=$2 url=$3
    if [[ ! -f "$file" ]]; then
        curl --fail --location --retry 2 --max-time 180 --proto '=https' --proto-redir '=https' \
            -o "$file.part" "$url"
        echo "$hash  $file.part" | sha256sum --check
        mv "$file.part" "$file"
    fi
    echo "$hash  $file" | sha256sum --check
}
fetch src.tar.gz 40ff1568af151959933699fcbf2db3ee3c62fa9559557dbf61a65e7a12cd335d \
    https://codeload.github.com/xiph/rnnoise/tar.gz/372f7b4b76cde4ca1ec4605353dd17898a99de38
fetch rn.tar.gz 4ac81c5c0884ec4bd5907026aaae16209b7b76cd9d7f71af582094a2f98f4b43 \
    https://media.xiph.org/rnnoise/models/rnnoise_data-0b50c45.tar.gz
tar -xzf "$cache/src.tar.gz" --strip-components=1
tar -xzf "$cache/rn.tar.gz" src/rnnoise_data.h
# Keep the network layout only. Exclude all initialized tensors even from the compilation unit.
echo '#include "rnnoise_data.h"' > src/layout.c
tar -xOzf "$cache/rn.tar.gz" src/rnnoise_data.c | sed -n '/^int init_rnnoise(/,/^}/p' >> src/layout.c
grep -q '^int init_rnnoise(' src/layout.c
python3 "$root/native/rnnoise/prepare.py" "$out/assets/rnnoise-LICENSE.txt"
flags=(-std=gnu11 -O3 -fPIC -shared -fvisibility=hidden -DUSE_WEIGHTS_FILE -Iinclude -Isrc
    "$root/native/rnnoise/preview.c"
    "$root/native/rnnoise/stream.c"
    src/{denoise,rnn,pitch,kiss_fft,celt_lpc,nnet,nnet_default,parse_lpcnet_weights,layout,rnnoise_tables}.c
    -Wl,-z,defs -Wl,-z,max-page-size=16384 -lm)
for pair in arm64-v8a:aarch64-linux-android armeabi-v7a:armv7a-linux-androideabi; do
    abi=${pair%:*}
    compiler="$bin/${pair#*:}26-clang"
    target="$out/jniLibs/$abi/libdpcall_rnnoise.so"
    mkdir -p "$(dirname "$target")"
    "$compiler" -std=gnu11 -O2 -Wall -Werror -fPIE -pie -Wl,-z,max-page-size=16384 -Wl,-s \
        "$root/native/sim/host_voice.c" -ldl -o "$(dirname "$target")/libdpcall_sim.so"
    "$compiler" "${flags[@]}" -Wl,-soname,libdpcall_rnnoise.so -Wl,-s -o "$target"
    "$bin/llvm-readelf" --dyn-syms -W "$target" | grep 'RnnoisePreview_processChecked'
    "$bin/llvm-readelf" --dyn-syms -W "$target" | grep "RnnoiseStream_filter"
    test "$(stat -c%s "$target")" -lt 500000
done
# The exact JNI adapter can be exercised on the build host without a phone.
if [[ -n "${JAVA_HOME:-}" ]]; then
    gcc "${flags[@]}" -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -o "$out/host.so"
    gcc -std=gnu11 -Wall -Werror "$root/native/sim/test_host_voice.c" -ldl -o "$out/test-host-voice"
    "$out/test-host-voice"
fi
