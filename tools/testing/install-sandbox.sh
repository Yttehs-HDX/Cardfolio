#!/usr/bin/env bash
set -euo pipefail

[[ $# == 1 ]] || { echo 'Usage: install-sandbox.sh DEVICE_SERIAL' >&2; exit 1; }
serial=$1
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo 'Only an explicitly selected emulator is supported.' >&2; exit 1; }
sdk=${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}
build_tools="$sdk/build-tools/36.0.0"
aapt="$build_tools/aapt"
apksigner="$build_tools/apksigner"
app=app/build/outputs/apk/sandbox/app-sandbox.apk
test=app/build/outputs/apk/androidTest/sandbox/app-sandbox-androidTest.apk
adb_cmd=(adb -s "$serial")

[[ $("${adb_cmd[@]}" get-state) == device ]]
[[ $("${adb_cmd[@]}" shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]] || { echo 'Target is not an emulator.' >&2; exit 1; }
package_of() { "$aapt" dump badging "$1" | sed -n "s/^package: name='\([^']*\)'.*/\1/p"; }
[[ $(package_of "$app") == com.shettydev.cardfolio.sandbox ]]
[[ $(package_of "$test") == com.shettydev.cardfolio.sandbox.test ]]
manifest=$("$aapt" dump xmltree "$test" AndroidManifest.xml)
grep -F 'android:targetPackage(0x01010021)="com.shettydev.cardfolio.sandbox"' <<<"$manifest" >/dev/null
grep -F 'android:name(0x01010003)="com.shettydev.cardfolio.SandboxTestRunner"' <<<"$manifest" >/dev/null
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cert() { bash "$apksigner" verify --print-certs "$1" | sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' | sort; }
app_cert=$(cert "$app")
test_cert=$(cert "$test")
[[ -n "$app_cert" && "$app_cert" == "$test_cert" ]] || { echo 'App and test APK signatures differ; stopped.' >&2; exit 1; }
packages=$("${adb_cmd[@]}" shell pm list packages | tr -d '\r')
for item in "$app:com.shettydev.cardfolio.sandbox" "$test:com.shettydev.cardfolio.sandbox.test"; do
  apk=${item%%:*}
  package=${item#*:}
  expected=$(cert "$apk")
  [[ -n "$expected" ]]
  if grep -Fx "package:$package" <<<"$packages" >/dev/null; then
    remote=$("${adb_cmd[@]}" shell pm path "$package" | tr -d '\r' | sed -n 's/^package://p' | head -1)
    [[ -n "$remote" ]]
    "${adb_cmd[@]}" pull "$remote" "$work/installed.apk" >/dev/null
    [[ $(cert "$work/installed.apk") == "$expected" ]] || { echo "Signature mismatch for $package; stopped." >&2; exit 1; }
  fi
done
"${adb_cmd[@]}" install -r "$app"
"${adb_cmd[@]}" install -r -t "$test"
"${adb_cmd[@]}" shell pm list instrumentation | tr -d '\r' | grep -F 'instrumentation:com.shettydev.cardfolio.sandbox.test/com.shettydev.cardfolio.SandboxTestRunner (target=com.shettydev.cardfolio.sandbox)'
