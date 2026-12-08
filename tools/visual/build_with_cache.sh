#!/usr/bin/env bash
set -euo pipefail
task="$1"; shift
log=$(mktemp)
trap 'rm -f "$log"' EXIT
run() { ./gradlew "$task" --no-daemon --no-configuration-cache --stacktrace "$@" 2>&1 | tee "$log"; }
if run --offline "$@"; then exit 0; fi
if grep -Eqi '(^|[[:space:]])e: file:|Compilation error|There were failing tests|AssertionError' "$log"; then exit 1; fi
if ! grep -Eqi 'No cached|offline mode|Plugin \[id:.*\] was not found|status code (429|502|503|504)|Read timed out|Connection reset' "$log"; then exit 1; fi
for attempt in 1 2 3 4; do
  if run "$@"; then exit 0; fi
  if grep -Eqi '(^|[[:space:]])e: file:|Compilation error|There were failing tests|AssertionError' "$log"; then exit 1; fi
  if ! grep -Eqi 'status code (429|502|503|504)|Too Many Requests|Read timed out|Connection reset|Plugin \[id:.*foojay.*\] was not found' "$log"; then exit 1; fi
  if [[ "$attempt" == 4 ]]; then exit 1; fi
  sleep "$((45 * (1 << (attempt - 1))))"
done
