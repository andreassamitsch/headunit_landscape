#!/usr/bin/env bash
set -euo pipefail
helper="$(cd "$(dirname "$0")" && pwd)/gradle_offline_first.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
cat > gradlew <<'MOCK'
#!/usr/bin/env bash
set -eu
offline=false
for a in "$@"; do [[ "$a" != --offline ]] || offline=true; done
printf '%s\n' "$offline" >> calls
case "$SCENARIO" in
 warm) exit 0 ;;
 cold) if $offline; then echo 'No cached version of library available for offline mode'; exit 1; fi ;;
 rate) if $offline; then echo 'No cached resource available for offline mode'; exit 1; fi
       if [[ $(wc -l < calls) -lt 4 ]]; then echo 'Received status code 429 from server: Too Many Requests'; exit 1; fi ;;
 compile) echo 'e: file:///src/Test.kt:10: unresolved reference'; echo 'No cached resource available for offline mode'; exit 1 ;;
 assertion) echo 'There were failing tests'; echo 'Received status code 429'; exit 1 ;;
 plugin) if $offline; then echo "Plugin [id: 'org.gradle.toolchains.foojay-resolver-convention', version: '1.0.0'] was not found"; exit 1; fi ;;
 permanent) echo 'Invalid configuration'; exit 1 ;;
 exhausted) echo 'Received status code 429 from server'; exit 1 ;;
 online_compile) if $offline; then echo 'No cached resource available for offline mode'; else echo 'e: file:///src/Test.kt:10: unresolved reference'; echo 'Received status code 429'; fi; exit 1 ;;
esac
MOCK
chmod +x gradlew
export CI_GRADLE_RETRY_BASE_SECONDS=0
unset GITHUB_STEP_SUMMARY
check() {
  local scenario="$1" expected="$2" calls_expected="$3" actual=0
  rm -f calls
  SCENARIO="$scenario" bash "$helper" :androidApp:testDebugUnitTest test.log || actual=$?
  [[ "$actual" == "$expected" && "$(wc -l < calls)" == "$calls_expected" ]] || {
    echo "FAIL: $scenario actual=$actual calls=$(wc -l < calls)" >&2; exit 1;
  }
}
check warm 0 1
check cold 0 2
check rate 0 4
check compile 1 1
check assertion 1 1
check plugin 0 2
check permanent 1 1
check exhausted 1 5
check online_compile 1 2
echo '9 offline-first policy tests passed'
