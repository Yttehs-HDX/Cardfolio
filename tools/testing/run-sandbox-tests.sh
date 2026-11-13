#!/usr/bin/env bash
set -euo pipefail
[[ $# == 1 && "$1" =~ ^emulator-[0-9]+$ ]] || { echo 'Usage: run-sandbox-tests.sh EMULATOR_SERIAL' >&2; exit 1; }
adb_cmd=(adb -s "$1")
[[ $("${adb_cmd[@]}" get-state) == device ]]
[[ $("${adb_cmd[@]}" shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
"${adb_cmd[@]}" shell pm list instrumentation | tr -d '\r' | grep -Fx 'instrumentation:com.shettydev.cardfolio.sandbox.test/com.shettydev.cardfolio.SandboxTestRunner (target=com.shettydev.cardfolio.sandbox)' >/dev/null
./gradlew :app:assembleSandbox :app:assembleSandboxAndroidTest -PcardfolioDeviceCheck=false --no-daemon
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
for item in 'app/build/outputs/apk/sandbox/app-sandbox.apk:com.shettydev.cardfolio.sandbox' 'app/build/outputs/apk/androidTest/sandbox/app-sandbox-androidTest.apk:com.shettydev.cardfolio.sandbox.test'; do
  apk=${item%%:*}
  package=${item#*:}
  remote=$("${adb_cmd[@]}" shell pm path "$package" | tr -d '\r' | sed -n 's/^package://p')
  [[ -n "$remote" && "$remote" != *$'\n'* ]]
  "${adb_cmd[@]}" pull "$remote" "$work/installed.apk" >/dev/null
  cmp -s "$apk" "$work/installed.apk" || { echo "Installed APK differs for $package; stopped." >&2; exit 1; }
done
output="$work/instrumentation.txt"
"${adb_cmd[@]}" shell am instrument -w com.shettydev.cardfolio.sandbox.test/com.shettydev.cardfolio.SandboxTestRunner >"$output" 2>&1 || { cat "$output"; exit 1; }
cat "$output"
grep -Eq '^OK \([0-9]+ tests?\)' "$output" || exit 1
