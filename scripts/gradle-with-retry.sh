#!/usr/bin/env bash
# Retry only observed Maven/Gradle HTTP 429 resolution failures. Never mask build failures.
set -euo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
# On a restored CI cache, attempt the exact same task graph offline first.
# Plugin resolution in offline mode can report only a generic missing plugin marker.
# Fall back for that diagnostic as well as explicit missing cached dependencies.
# A compile/test/lint error is never a reason to run online.
if [[ "${GITHUB_ACTIONS:-}" == true && "${GRADLE_BUILD_ACTION_CACHE_RESTORED:-}" == true ]]; then
  set +e
  ./gradlew --offline "$@" 2>&1 | tee "$log"
  code=${PIPESTATUS[0]}
  set -e
  if [[ "$code" == 0 ]]; then exit 0; fi
  if ! grep -Eqi 'No cached (version|resource|listing)|not available for offline mode|not available in offline mode|No cached .* available for offline mode|Plugin \[id: .*\] was not found in any of the following sources|could not resolve plugin artifact' "$log"; then
    exit "$code"
  fi
  echo "::notice::Offline cache incomplete; resolving missing dependencies using the normal repositories"
fi
for attempt in 1 2 3; do
  set +e
  ./gradlew "$@" 2>&1 | tee "$log"
  code=${PIPESTATUS[0]}
  set -e
  if [[ "$code" == 0 ]]; then exit 0; fi
  if [[ "$attempt" == 3 ]] || ! grep -Eq 'Received status code 429 from server|HTTP (status code )?429' "$log"; then
    exit "$code"
  fi
  echo "::warning::Dependency service rate limited (429); retry $attempt/2"
  sleep "$((attempt * 45))"
done
