#!/usr/bin/env bash
# Validate the actual generated APK and corresponding native sources, never mask failures.
set -euo pipefail
dist=${1:?dist}
version=${2:?version}
code=${3:?versionCode}
package_name=com.dpsmpx.dpcall
if [ "${4:-}" = "--debug" ]; then package_name+=.debug; fi
apk="$dist/DP_Call.apk"
apks=("$dist"/*.apk)
[ "${#apks[@]}" -eq 1 ] && [ "${apks[0]}" = "$apk" ] || {
  echo "Expected exactly one DP_Call.apk" >&2
  exit 1
}
(cd "$dist" && sha256sum --strict --check SHA256SUMS.txt)
build_tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
apksigner="$build_tools/apksigner"
aapt="$build_tools/aapt"
test -s "$apk"
# Capture the verifier's exit code before inspecting its output.
verification=$("$apksigner" verify --print-certs "$apk")
printf '%s\n' "$verification"
digest=$(printf '%s\n' "$verification" | sed -n 's/.*certificate SHA-256 digest: //p' | sort -u)
[[ "$digest" =~ ^[0-9a-fA-F]{64}$ ]]
# A stable main release must update existing installations signed by the project.
if [[ "${GITHUB_REF:-}" == refs/heads/main && "${GITHUB_EVENT_NAME:-}" != pull_request && "$version" != *-* && "$package_name" == com.dpsmpx.dpcall ]]; then
  grep -Fxq "AllowedAPKSigningKeys: $digest" docs/fdroid/com.dpsmpx.dpcall.yml || {
    echo "Unexpected signing certificate for stable DP Call release" >&2
    exit 1
  }
fi
badging=$("$aapt" dump badging "$apk")
package=$(printf '%s\n' "$badging" | grep '^package: ')
[[ "$package" == *"name='$package_name'"* ]]
[[ "$package" == *"versionCode='$code'"* ]]
[[ "$package" == *"versionName='$version'"* ]]
echo "$(basename "$apk"): $(stat -c %s "$apk") bytes; package/version/signature verified"
python3 - "$apk" <<'PY'
import sys
import zipfile
import os

path = sys.argv[1]
with zipfile.ZipFile(path) as apk:
    names = apk.namelist()
    assert len(names) == len(set(names)), f"duplicate ZIP entry: {path}"
    assert apk.testzip() is None, f"ZIP CRC failure: {path}"
    expected = {"AndroidManifest.xml", "classes.dex", "assets/carrier-licenses.txt", "assets/about/maven.txt",
                "assets/about/binary-notices.txt", "assets/about/coverage.tsv", "assets/about/project-GPL-3.0.txt",
                "assets/about/historical-MIT.txt", "assets/about/getstream.txt"}
    for abi in ("arm64-v8a", "armeabi-v7a"):
        for lib in ("libgojni.so", "libvosk.so", "libjnidispatch.so"):
            expected.add(f"lib/{abi}/{lib}")
        expected.add(f"lib/{abi}/libtor.so")
        expected.add(f"lib/{abi}/libjingle_peerconnection_so.so")
    expected.update({"assets/about/tor-wrapper.txt", "assets/builtin_bridges.txt"})
    absent = expected.difference(names)
    assert not absent, f"missing entries in {path}: {sorted(absent)}"
    for name in sorted(expected):
        assert apk.getinfo(name).file_size > 0, f"empty entry: {name}"
    print(f"{os.path.basename(path)}: ZIP integrity, assets, both ARM ABIs and native libraries verified")
PY
# Reuse the same source completeness gates used by the repair-source workflow.
list=$(mktemp)
trap 'rm -f "$list"' EXIT
tar -tzf "$dist/DP_Call-native-sources.tar.gz" > "$list"
for file in './carrier-upstream/vendor/gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird/LICENSE-GPL3.txt' './carrier-upstream/vendor/github.com/tladesignz/IPtProxy.git/controller.go' './carrier-upstream/native-module-versions.txt' './carrier-upstream/dpcallmobile/mobile.go'; do
  grep -Fx "$file" "$list"
done
echo "Native source archive verified"
