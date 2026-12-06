#!/usr/bin/env bash
# Execute real Gradle tasks offline first; never ignore compile or test failures.
set -euo pipefail
task="$1"
log="$2"
shift 2
args=("$@")
report() {
  printf '%s\n' "$*"
  if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then printf '%s\n' "$*" >> "$GITHUB_STEP_SUMMARY"; fi
}
real_failure() {
  grep -Eqi '(^|[[:space:]])e: file:|Compilation error|[0-9]+ tests completed, [1-9][0-9]* failed|There were failing tests|AssertionError' "$1"
}
cache_miss() {
  grep -Eqi 'No cached (version|resource|artifact|metadata)|not available (in|for) offline mode|available for offline mode|Could not resolve.*offline|Plugin \[id:.*\] was not found|Could not find.*offline' "$1"
}
transient() {
  grep -Eqi '(status code|HTTP|response code)[[:space:]]+(429|502|503|504)|Too Many Requests|Read timed out|Connection reset|Connection timed out|Temporary failure in name resolution|Plugin \[id: .org.gradle.toolchains.foojay-resolver-convention., version: .1\.0\.0.\] was not found' "$1"
}
gradle() {
  ./gradlew "$task" --no-daemon --no-configuration-cache --stacktrace "$@" "${args[@]}" 2>&1 | tee "$log"
}
if gradle --offline; then
  report "Offline Gradle task passed: $task"
  exit 0
fi
if real_failure "$log"; then
  report "Compile/test failure; no retry: $task"
  exit 1
fi
if ! cache_miss "$log" && ! transient "$log"; then
  report "Unexpected offline failure; no retry: $task"
  exit 1
fi
report "Cache miss or transient download failure: $task; allow online resolution"
base="${CI_GRADLE_RETRY_BASE_SECONDS:-45}"
for attempt in 1 2 3 4; do
  if gradle; then
    report "Online Gradle task passed: $task (attempt $attempt)"
    exit 0
  fi
  if real_failure "$log" || ! transient "$log" || [[ "$attempt" == 4 ]]; then
    report "Gradle failed; no further retry: $task"
    exit 1
  fi
  wait=$((base * (1 << (attempt - 1))))
  report "Transient dependency error: $task; retry after ${wait}s"
  sleep "$wait"
done
exit 1
