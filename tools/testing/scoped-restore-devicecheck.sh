#!/usr/bin/env bash
set -euo pipefail
[[ $# == 2 && "$1" == 9a0b93c5 ]] || { echo 'Expected the PJF110 device serial and an isolated test name.' >&2; exit 1; }
case "$2" in
  restore) test_class=com.shettydev.cardfolio.backup.PortableRestorePrototypeTest ;;
  export) test_class=com.shettydev.cardfolio.backup.PortableSnapshotExporterTest ;;
  backup-ui) test_class=com.shettydev.cardfolio.backup.BackupScreenUiTest ;;
  backup-picker) test_class=com.shettydev.cardfolio.backup.BackupPickerDeviceTest ;;
  pinned-images) test_class=com.shettydev.cardfolio.backup.PinnedImageDirectoryTest ;;
  backup-transfer) test_class=com.shettydev.cardfolio.backup.BackupTransferDeviceTest ;;
  credential-cancellation) test_class=com.shettydev.cardfolio.wealthfolio.RemoteCredentialCancellationTest ;;
  credential-deletion) test_class=com.shettydev.cardfolio.wealthfolio.RemoteCredentialDeletionTest ;;
  image-safety) test_class=com.shettydev.cardfolio.ImageSafetyTest ;;
  storage) test_class=com.shettydev.cardfolio.AppStorageTest ;;
  touch) test_class=com.shettydev.cardfolio.WalletTouchRefinementTest ;;
  gestures) test_class=com.shettydev.cardfolio.WalletGestureTest ;;
  topbar) test_class=com.shettydev.cardfolio.WalletTopBarTest ;;
  editor-back) test_class=com.shettydev.cardfolio.CardEditorBackTest ;;
  accessibility) test_class=com.shettydev.cardfolio.CardAccessibilityTest ;;
  carousel) test_class=com.shettydev.cardfolio.WalletCarouselInteractionTest ;;
  reduced-motion) test_class=com.shettydev.cardfolio.ReducedMotionInteractionTest ;;
  pending-reorder) test_class=com.shettydev.cardfolio.WalletPendingReorderTest ;;
  detail) test_class=com.shettydev.cardfolio.CardDetailNavigationTest ;;
  detail-no-motion) test_class=com.shettydev.cardfolio.CardDetailNoMotionTest ;;
  settings) test_class=com.shettydev.cardfolio.WalletSettingsNavigationTest ;;
  layout-switcher) test_class=com.shettydev.cardfolio.WalletLayoutSwitcherTest ;;
  editor) test_class=com.shettydev.cardfolio.ImageEditorConcurrencyTest ;;
  *) echo 'Unknown isolated test.' >&2; exit 1 ;;
esac
sdk=${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}
aapt="$sdk/build-tools/36.0.0/aapt"
apksigner="$sdk/build-tools/36.0.0/apksigner"
app=app/build/outputs/apk/devicecheck/app-devicecheck.apk
test=app/build/outputs/apk/androidTest/devicecheck/app-devicecheck-androidTest.apk
adb_cmd=(adb -s "$1")
[[ $("${adb_cmd[@]}" get-state) == device ]]
[[ $("${adb_cmd[@]}" shell getprop ro.product.model | tr -d '\r') == PJF110 ]]
[[ $("${adb_cmd[@]}" shell getprop ro.kernel.qemu | tr -d '\r') != 1 ]]
package_of() { "$aapt" dump badging "$1" | sed -n "s/^package: name='\([^']*\)'.*/\1/p"; }
[[ $(package_of "$app") == com.shettydev.cardfolio.safetycheck ]]
[[ $(package_of "$test") == com.shettydev.cardfolio.safetycheck.test ]]
manifest=$("$aapt" dump xmltree "$test" AndroidManifest.xml)
grep -F 'android:targetPackage(0x01010021)="com.shettydev.cardfolio.safetycheck"' <<<"$manifest" >/dev/null
grep -F 'android:name(0x01010003)="com.shettydev.cardfolio.ScopedRestoreTestRunner"' <<<"$manifest" >/dev/null
cert() { bash "$apksigner" verify --print-certs "$1" | sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' | sort; }
app_cert=$(cert "$app")
test_cert=$(cert "$test")
[[ -n "$app_cert" && "$app_cert" == "$test_cert" ]] || { echo 'Candidate APK signatures differ; stopped.' >&2; exit 1; }
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
for item in "$app:com.shettydev.cardfolio.safetycheck" "$test:com.shettydev.cardfolio.safetycheck.test"; do
  apk=${item%%:*}
  package=${item#*:}
  remote=$("${adb_cmd[@]}" shell pm path "$package" | tr -d '\r' | sed -n 's/^package://p')
  [[ -n "$remote" && "$remote" != *$'\n'* ]]
  "${adb_cmd[@]}" pull "$remote" "$work/installed.apk" >/dev/null
  [[ $(cert "$work/installed.apk") == "$(cert "$apk")" ]] || { echo "Signature mismatch for $package; stopped." >&2; exit 1; }
done
for apk in "$app" "$test"; do
  if ! timeout 120s "${adb_cmd[@]}" install --no-streaming -r -t "$apk"; then
    echo 'Update did not complete; inspect device package state before any further action.' >&2
    exit 1
  fi
done
for item in "$app:com.shettydev.cardfolio.safetycheck" "$test:com.shettydev.cardfolio.safetycheck.test"; do
  apk=${item%%:*}
  package=${item#*:}
  remote=$("${adb_cmd[@]}" shell pm path "$package" | tr -d '\r' | sed -n 's/^package://p')
  [[ -n "$remote" && "$remote" != *$'\n'* ]]
  "${adb_cmd[@]}" pull "$remote" "$work/installed.apk" >/dev/null
  cmp -s "$apk" "$work/installed.apk" || { echo "Installed APK differs for $package; stopped." >&2; exit 1; }
done
"${adb_cmd[@]}" shell pm list instrumentation | tr -d '\r' | grep -Fx 'instrumentation:com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner (target=com.shettydev.cardfolio.safetycheck)'
output="$work/instrumentation.txt"
"${adb_cmd[@]}" shell am instrument -w -e class "$test_class" com.shettydev.cardfolio.safetycheck.test/com.shettydev.cardfolio.ScopedRestoreTestRunner >"$output" 2>&1 || { cat "$output"; exit 1; }
cat "$output"
grep -Eq '^OK \([0-9]+ tests?\)' "$output" || exit 1
