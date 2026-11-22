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
mapfile -t classes < <(
  find app/src/androidTest/java/com/shettydev/cardfolio -name '*Test.kt' -printf '%P\n' |
    sed -E 's#/#.#g; s#\.kt$##' |
    awk -F. '$NF !~ /^(WalletGestureTest|BackupPickerDeviceTest|BackupTransferDeviceTest|PinnedImageDirectoryTest|SandboxRestoreMigrationTest|PinnedRegularFileTest|SandboxInPlaceRecoveryTest|PortableRestorePrototypeTest|PortableSnapshotExporterTest|BackupScreenUiTest|RemoteCredentialCancellationTest|RemoteCredentialDeletionTest|ImageSafetyTest|AppStorageTest|ImageEditorConcurrencyTest|WalletTouchRefinementTest|WalletTopBarTest|CardEditorBackTest|CardAccessibilityTest|WalletCarouselInteractionTest|ReducedMotionInteractionTest|WalletPendingReorderTest|CardDetailNavigationTest|CardDetailNoMotionTest|WalletSettingsNavigationTest|WalletLayoutSwitcherTest)$/ { print "com.shettydev.cardfolio." $0 }' |
    sort
)
[[ ${#classes[@]} -gt 0 ]]
failed=0
for class in "${classes[@]}"; do
  echo "=== $class ==="
  "${adb_cmd[@]}" shell pm clear com.shettydev.cardfolio.sandbox >/dev/null
  log="$work/${class//./_}.txt"
  if ! "${adb_cmd[@]}" shell am instrument -w -e class "$class" com.shettydev.cardfolio.sandbox.test/com.shettydev.cardfolio.SandboxTestRunner >"$log" 2>&1 ||
     ! grep -Eq '^OK \([0-9]+ tests?\)' "$log"; then
    echo "FAILED: $class"
    cat "$log"
    failed=1
  else
    grep -E '^OK \([0-9]+ tests?\)' "$log" | tail -1
  fi
done
[[ $failed == 0 ]]
