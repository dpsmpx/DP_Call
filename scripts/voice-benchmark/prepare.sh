#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Reference host: Debian 13 x86-64, libwebrtc-audio-processing-1-3 (1.3-3+b1).
set -euo pipefail
src=$(cd "$(dirname "$0")" && pwd)
mkdir -p "${1:?pass a work directory outside tracked sources}"
cd "$1"

fetch() {
    local file=$1 digest=$2 url=$3
    if [[ ! -f "$file" ]]; then
        curl --fail --location --retry 2 --max-time 180 --proto '=https' --proto-redir '=https' \
            -o "$file.part" "$url"
        echo "$digest  $file.part" | sha256sum --check
        mv "$file.part" "$file"
    fi
    echo "$digest  $file" | sha256sum --check
}

fetch src.tar.gz 975488a6b6ed404b176f9e7a72b418470e50b1e7596f875eb7799f5b785e3ebf \
    https://codeload.github.com/xiph/rnnoise/tar.gz/904a876dce1f9ab8860c0a5000ed151f9f6eef58
fetch rn.tar.gz 4ac81c5c0884ec4bd5907026aaae16209b7b76cd9d7f71af582094a2f98f4b43 \
    https://media.xiph.org/rnnoise/models/rnnoise_data-0b50c45.tar.gz
fetch gtcrn.onnx b4718df6228e7bdf1a8a435cf98f838636eb2fd331acabf86ba87c5192ebcb87 \
    https://raw.githubusercontent.com/Xiaobin-Rong/gtcrn/502ebfab64da7c4a9af78dcb9c6ceef1ebb01c73/stream/onnx_models/gtcrn_simple.onnx
fetch deep-filter 70775e251eee44c0f2451a1e833326cf8bcbbe304d3e7cd12851e6fce72ef7da \
    https://github.com/Rikorose/DeepFilterNet/releases/download/v0.5.6/deep-filter-0.5.6-x86_64-unknown-linux-musl
chmod u+x deep-filter
fetch w.deb 453cbc273edd4353768cdf7ae0ca28086acda09118d72142dd3257655b78ba7e \
    https://deb.debian.org/debian/pool/main/w/webrtc-audio-processing/libwebrtc-audio-processing-dev_1.3-3+b1_amd64.deb
fetch a.deb 5036eacaaa092524fa2fdb2ae6ce0db188ee2c6a742dc3d6986151ab2dfc8a92 \
    https://deb.debian.org/debian/pool/main/a/abseil/libabsl-dev_20240722.0-4_amd64.deb

test "$(dpkg-query -W -f='${Version}' libwebrtc-audio-processing-1-3)" = '1.3-3+b1' || {
    echo 'Expected libwebrtc-audio-processing-1-3 version 1.3-3+b1' >&2
    exit 1
}
dpkg-deb -x w.deb hdr
dpkg-deb -x a.deb hdr
mkdir -p native
tar -xzf src.tar.gz -C native --strip-components=1
tar -xzf rn.tar.gz -C native src/rnnoise_data.c src/rnnoise_data.h
(
    cd native
    gcc -O3 -march=native -fPIC -Iinclude -Isrc -c \
        src/{denoise,rnn,pitch,kiss_fft,celt_lpc,nnet,nnet_default,parse_lpcnet_weights,rnnoise_data,rnnoise_tables}.c
)
g++ -O3 -std=c++17 -fPIC -shared -Wl,-z,defs -DWEBRTC_POSIX -DWEBRTC_LIBRARY_IMPL \
    -Ihdr/usr/include -Ihdr/usr/include/webrtc-audio-processing-1 -Inative/include \
    "$src/filters.cc" native/{denoise,rnn,pitch,kiss_fft,celt_lpc,nnet,nnet_default,parse_lpcnet_weights,rnnoise_data,rnnoise_tables}.o \
    -l:libwebrtc-audio-processing-1.so.3 -lm -o filters.so
