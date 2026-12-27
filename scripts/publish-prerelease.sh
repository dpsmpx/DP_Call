#!/usr/bin/env bash
# Publish a successful manual release build without rebuilding or using the signing key.
set -euo pipefail

[[ "$SOURCE_RUN_ID" =~ ^[1-9][0-9]*$ ]]
[[ "$GITHUB_REF" =~ ^refs/heads/release/([0-9]+\.[0-9]+\.[0-9]+-rc[0-9]+)$ ]]
version=${BASH_REMATCH[1]}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
api="repos/$GH_REPO"
run="$api/actions/runs/$SOURCE_RUN_ID"
gh api "$run" > "$work/run.json"
jq -e --arg branch "${GITHUB_REF#refs/heads/}" --arg repo "$GH_REPO" '
  .head_repository.full_name == $repo and .head_branch == $branch and
  .path == ".github/workflows/build.yml" and .event == "workflow_dispatch" and
  .status == "completed" and .conclusion == "success"
' "$work/run.json" >/dev/null
sha=$(jq -er .head_sha "$work/run.json")
number=$(jq -er .run_number "$work/run.json")
[[ "$sha" =~ ^[0-9a-f]{40}$ && "$number" =~ ^[1-9][0-9]*$ ]]
git merge-base --is-ancestor "$sha" HEAD
git show "$sha:app/build.gradle.kts" > "$work/build.gradle.kts"
test "$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' "$work/build.gradle.kts")" = "$version"
code=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' "$work/build.gradle.kts")
[[ "$code" =~ ^[0-9]+$ ]]
tag="v$version-build.$number"
if git show-ref --verify --quiet "refs/tags/$tag"; then
  test "$(git rev-parse "refs/tags/$tag^{commit}")" = "$sha"
fi
echo "Checking $tag from $sha"

gh api "$run/artifacts?name=apk" | jq -e '
  [.artifacts[] | select(.name == "apk" and .expired == false)] |
  if length == 1 then .[0] else error("Expected one unexpired apk artifact") end
' > "$work/artifact.json"
id=$(jq -er .id "$work/artifact.json")
digest=$(jq -er .digest "$work/artifact.json")
[[ "$id" =~ ^[0-9]+$ && "$digest" =~ ^sha256:[0-9a-f]{64}$ ]]
gh api "$api/actions/artifacts/$id/zip" > "$work/apk.zip"
echo "${digest#sha256:}  $work/apk.zip" | sha256sum --check -
files=(DP_Call.apk DP_Call-native-sources.tar.gz SHA256SUMS.txt)
diff <(printf '%s\n' "${files[@]}" | sort) <(unzip -Z1 "$work/apk.zip" | sort)
dist="$work/dist"
mkdir "$dist"
for file in "${files[@]}"; do unzip -p "$work/apk.zip" "$file" > "$dist/$file"; done
(cd "$dist" && sha256sum DP_Call.apk DP_Call-native-sources.tar.gz | cmp - SHA256SUMS.txt)
bash scripts/verify-integration-artifacts.sh "$dist" "$version" "$code"
# Only distribute an APK signed with the project's registered release certificate.
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
cert=$("$tools/apksigner" verify --print-certs "$dist/DP_Call.apk" | sed -n 's/.*certificate SHA-256 digest: //p')
grep -Fx "AllowedAPKSigningKeys: $cert" docs/fdroid/com.dpsmpx.dpcall.yml
test -n "$cert"

# Resume our matching draft, but never replace a published tag or a different build.
gh api "$api/releases?per_page=100" --paginate | jq -s --arg tag "$tag" '
  [ .[][] | select(.tag_name == $tag) ] |
  if length > 1 then error("Ambiguous tag") else .[0] end
' > "$work/release.json"
if jq -e '. == null' "$work/release.json" >/dev/null; then
  git show "$sha:fastlane/metadata/android/ru-RU/changelogs/$code.txt" > "$work/notes.md"
  gh api "$api/releases" -X POST -f tag_name="$tag" -f target_commitish="$sha" \
    -f name="DP Call ${tag#v}" -F draft=true -F prerelease=true -f make_latest=false \
    -F body=@"$work/notes.md" > "$work/release.json"
fi
jq -e --arg sha "$sha" '.target_commitish == $sha and .draft and .prerelease' "$work/release.json" >/dev/null
release="$api/releases/$(jq -er .id "$work/release.json")"
for file in "${files[@]}"; do
  if ! jq -e --arg name "$file" 'any(.assets[]; .name == $name)' "$work/release.json" >/dev/null; then
    gh release upload "$tag" "$dist/$file" --repo "$GH_REPO"
  fi
done
gh api "$release" > "$work/upload.json"
jq -e '.draft and .prerelease and (.assets | length == 3)' "$work/upload.json" >/dev/null
for file in "${files[@]}"; do
  expected="sha256:$(sha256sum "$dist/$file" | cut -d' ' -f1)"
  jq -e --arg file "$file" --arg digest "$expected" \
    'any(.assets[]; .name == $file and .state == "uploaded" and .digest == $digest)' "$work/upload.json" >/dev/null
done
gh api "$release" -X PATCH -F draft=false -F prerelease=true -f make_latest=false \
  --jq '.html_url' | tee -a "$GITHUB_STEP_SUMMARY"
