#!/usr/bin/env bash
set -euo pipefail
project=$(cd "$(dirname "$0")/.." && pwd)
upstream="$project/.build/carrier-upstream"
revision=a26b5555728e5b3e990b8204f7663cc742c9de3b
if [ ! -d "$upstream/.git" ]; then
  mkdir -p "$(dirname "$upstream")"
  git clone --filter=blob:none --no-checkout https://github.com/kulikov0/whitelist-bypass.git "$upstream"
fi
git -C "$upstream" checkout --force --detach "$revision"
[ "$(git -C "$upstream" rev-parse HEAD)" = "$revision" ]
git -C "$upstream" apply "$project/carrier/upstream.patch"
cp "$project/carrier/vk_initiator_test.go.in" "$upstream/relay/pion/headless-joiner-common/dpcall_initiator_test.go"
mkdir -p "$upstream/dpcallmobile"
cp "$project"/carrier/*.go "$upstream/dpcallmobile/"
cd "$upstream"
# Previous source bundles may leave a vendor tree for the Tor graph.
rm -rf "$upstream/vendor"
go test -race ./dpcallmobile
go test -race ./relay/pion/headless-joiner-common -run '^TestDPCall'
# Tor binds IPtProxy and the carrier in ONE Go runtime, not two libgojni.so files.
ipt="$project/.build/iptproxy-source"
ipt_revision=46552b8422a200e3e69aa3686b6278be945138a5
if [ ! -d "$ipt/.git" ]; then
  git clone --filter=blob:none --no-checkout https://github.com/tladesignz/IPtProxy.git "$ipt"
fi
git -C "$ipt" checkout --force --detach "$ipt_revision"
[ "$(git -C "$ipt" rev-parse HEAD)" = "$ipt_revision" ]
git -C "$ipt" submodule update --init --recursive
[ "$(git -C "$ipt/dnstt" rev-parse HEAD)" = "f1b9b97a269f83bad41d2ceef291b4d2c161cd11" ]
cp "$ipt/LICENSE" "$ipt/IPtProxy.go/LICENSE"
cp "$project/carrier/tor_test.go.in" "$ipt/IPtProxy.go/dpcall_test.go"
cp "$project/carrier/tor.mod" "$upstream/tor.mod"
cp "$project/carrier/tor.sum" "$upstream/tor.sum"
# Test the room TURN/DTLS path again with Tor's selected dependency versions.
go test -mod=readonly -modfile=tor.mod -race ./dpcallmobile
go test -mod=readonly -modfile=tor.mod -race ./relay/pion/headless-joiner-common -run '^TestDPCall'
go test -mod=readonly -modfile=tor.mod -race github.com/tladesignz/IPtProxy.git -run '^TestDPCall'
if [ "${1:-}" = "test" ]; then exit 0; fi
mobile_version=v0.0.0-20260508232728-bebd421c7fa8
go install golang.org/x/mobile/cmd/gomobile@"$mobile_version"
go install golang.org/x/mobile/cmd/gobind@"$mobile_version"

notices() {
  local output="$1"; shift
  mkdir -p "$(dirname "$output")"
  cp "$project/carrier/UPSTREAM-LICENSE" "$output"
  printf '\n\nResolved Android Go modules (arm/arm64 imported package graphs):\n' >> "$output"
  local graph
  graph=$(mktemp)
  for arch in arm arm64; do
    GOOS=android GOARCH="$arch" GOARM=7 CGO_ENABLED=1 go list -deps -f '{{if .Module}}{{.Module.Path}}|{{.Module.Version}}|{{.Module.Dir}}{{end}}' "$@" >> "$graph"
  done
  sort -u "$graph" | while IFS='|' read -r name version module; do
    [ -n "$module" ] || continue
    printf '\n\nMODULE %s %s\n' "$name" "$version" >> "$output"
    local found=0
    for notice in "$module"/LICENSE* "$module"/COPYING* "$module"/NOTICE* "$module"/COPYRIGHT* "$module"/PATENTS* "$module"/AUTHORS*; do
      if [ -f "$notice" ]; then
        printf '\n%s\n' "$(basename "$notice")" >> "$output"
        cat "$notice" >> "$output"
        found=1
      fi
    done
    if [ "$found" -eq 0 ]; then
      printf '\nUNVERIFIED — no root license notice found for %s\n' "$name" >> "$output"
    fi
  done
  rm -f "$graph"
  cat "$(go env GOROOT)/LICENSE" >> "$output"
}
notices "$project/app/src/standard/assets/carrier-licenses.txt" ./dpcallmobile
"$(go env GOPATH)/bin/gomobile" bind -trimpath -ldflags="-s -w -checklinkname=0" -target=android/arm,android/arm64 -androidapi 26 -javapkg org.dpcall -o "$project/carrier/mobile.aar" ./dpcallmobile
cp go.mod standard.mod
cp go.sum standard.sum
cp tor.mod go.mod
cp tor.sum go.sum
mobile_version=v0.0.0-20260908204917-8b95e45f8d3e
go install golang.org/x/mobile/cmd/gomobile@"$mobile_version"
go install golang.org/x/mobile/cmd/gobind@"$mobile_version"
notices "$project/app/src/tor/assets/carrier-licenses.txt" ./dpcallmobile github.com/tladesignz/IPtProxy.git
"$(go env GOPATH)/bin/gomobile" bind -trimpath -ldflags="-s -w -checklinkname=0" -target=android/arm,android/arm64 -androidapi 26 -javapkg org.dpcall -o "$project/carrier/mobile-tor.aar" ./dpcallmobile github.com/tladesignz/IPtProxy.git


# Corresponding source, including the selected third-party modules and local
# replacements, is distributed beside the APKs (Tor bridges include GPL components).
# The second gomobile target is outside this module. Anchor it locally so
# vendor includes its complete import graph, not only the room carrier's graph.
mkdir -p dpcalltor
cp "$project/carrier/tor_dependencies.go.in" dpcalltor/deps.go
# Compare the source graph against the modules actually linked into both ABIs.
# Lazy metadata may add test-only modules; linked module versions must stay exact.
: > native-module-versions.txt
for abi in armeabi-v7a arm64-v8a; do
  unzip -p "$project/carrier/mobile-tor.aar" "jni/$abi/libgojni.so" > source-check.so
  go version -m source-check.so | awk '$1 == "dep" && $2 != "whitelist-bypass" { print $2, $3 }' >> native-module-versions.txt
done
rm source-check.so
sort -u -o native-module-versions.txt native-module-versions.txt
go list -mod=mod -deps ./dpcalltor > /dev/null
go list -m -f '{{.Path}} {{.Version}}' all | sort > source-modules.txt
comm -23 native-module-versions.txt source-modules.txt > missing-source-modules.txt
if [ -s missing-source-modules.txt ]; then
  cat missing-source-modules.txt >&2
  echo "Source versions differ from the modules linked into the APK" >&2
  exit 1
fi
go mod vendor
lyrebird=vendor/gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird
[ -s "$lyrebird/LICENSE-GPL3.txt" ]
[ -s "$lyrebird/transports/transports.go" ]
[ -s vendor/github.com/tladesignz/IPtProxy.git/controller.go ]
bundle="$project/.build/native-sources"
rm -rf "$bundle"
mkdir -p "$bundle/carrier-upstream" "$bundle/iptproxy-source"
git ls-files -z | tar --null -T - -cf - | tar -xf - -C "$bundle/carrier-upstream"
cp -a dpcallmobile dpcalltor vendor "$bundle/carrier-upstream/"
cp standard.mod standard.sum "$bundle/carrier-upstream/"
cp go.mod go.sum source-modules.txt native-module-versions.txt "$bundle/carrier-upstream/"
cp -a "$ipt/IPtProxy.go" "$ipt/dnstt" "$bundle/iptproxy-source/"
find "$bundle/iptproxy-source" -name .git -type f -delete
cp "$project/carrier/UPSTREAM.md" "$bundle/BUILD.md"
cp "$project/carrier/build.sh" "$bundle/build-reference.sh"
tar -czf "$project/carrier/native-sources.tar.gz" -C "$bundle" .
