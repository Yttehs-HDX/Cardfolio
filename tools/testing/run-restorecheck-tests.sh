#!/usr/bin/env bash
set -euo pipefail
[[ $# == 2 && "$1" == 9a0b93c5 ]] || { echo 'Usage: run-restorecheck-tests.sh 9a0b93c5 migration|pinned-file|in-place' >&2; exit 1; }
case "$2" in
  migration) test_class=com.shettydev.cardfolio.SandboxRestoreMigrationTest ;;
  pinned-file) test_class=com.shettydev.cardfolio.backup.PinnedRegularFileTest ;;
  in-place) test_class=com.shettydev.cardfolio.backup.SandboxInPlaceRecoveryTest ;;
  *) echo 'Unknown test class; stopped.' >&2; exit 1 ;;
esac
sdk=${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}
aapt="$sdk/build-tools/36.0.0/aapt"
app=app/build/outputs/apk/restorecheck/app-restorecheck.apk
test=app/build/outputs/apk/androidTest/restorecheck/app-restorecheck-androidTest.apk
adb_cmd=(adb -s "$1")
[[ $("${adb_cmd[@]}" get-state) == device ]]
[[ $("${adb_cmd[@]}" shell getprop ro.product.model | tr -d '\r') == PJF110 ]]
[[ $("${adb_cmd[@]}" shell getprop ro.kernel.qemu | tr -d '\r') != 1 ]]
package_of() { "$aapt" dump badging "$1" | sed -n "s/^package: name='\([^']*\)'.*/\1/p"; }
[[ $(package_of "$app") == com.shettydev.cardfolio.restorecheck ]]
[[ $(package_of "$test") == com.shettydev.cardfolio.restorecheck.test ]]
manifest=$("$aapt" dump xmltree "$test" AndroidManifest.xml)
grep -F 'android:targetPackage(0x01010021)="com.shettydev.cardfolio.restorecheck"' <<<"$manifest" >/dev/null
grep -F 'android:name(0x01010003)="com.shettydev.cardfolio.FreshRestoreTestRunner"' <<<"$manifest" >/dev/null
"${adb_cmd[@]}" shell pm list instrumentation | tr -d '\r' | grep -Fx 'instrumentation:com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner (target=com.shettydev.cardfolio.restorecheck)' >/dev/null
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
for item in "$app:com.shettydev.cardfolio.restorecheck" "$test:com.shettydev.cardfolio.restorecheck.test"; do
    apk=${item%%:*}
    package=${item#*:}
    remote=$("${adb_cmd[@]}" shell pm path "$package" | tr -d '\r' | sed -n 's/^package://p')
    [[ -n "$remote" && "$remote" != *$'\n'* ]]
    "${adb_cmd[@]}" pull "$remote" "$work/installed.apk" >/dev/null
    cmp -s "$apk" "$work/installed.apk" || { echo "Installed APK differs for $package; stopped." >&2; exit 1; }
done
output="$work/instrumentation.txt"
"${adb_cmd[@]}" shell am instrument -w -e class "$test_class" com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner >"$output" 2>&1 || { cat "$output"; exit 1; }
cat "$output"
grep -Eq '^OK \([0-9]+ tests?\)' "$output"
