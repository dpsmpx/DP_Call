#!/usr/bin/env bash
# Retry only observed Maven/Gradle HTTP 429 resolution failures. Never mask build failures.
set -euo pipefail
log=$(mktemp)
trap 'rm -f "$log"' EXIT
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
