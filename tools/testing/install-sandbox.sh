#!/usr/bin/env bash
set -euo pipefail

serial=${1:?Usage: install-sandbox.sh DEVICE_SERIAL}
sdk=${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}
build_tools="$sdk/build-tools/36.0.0"
aapt="$build_tools/aapt"
apksigner="$build_tools/apksigner"
app=app/build/outputs/apk/sandbox/app-sandbox.apk
test=app/build/outputs/apk/androidTest/sandbox/app-sandbox-androidTest.apk
adb_cmd=(adb -s "$serial")

[[ $("${adb_cmd[@]}" get-state) == device ]]
model=$("${adb_cmd[@]}" shell getprop ro.product.model | tr -d '\r')
[[ "$model" == PJF110 || "$serial" == emulator-* ]] || { echo "Unexpected device: $model" >&2; exit 1; }
package_of() { "$aapt" dump badging "$1" | sed -n "s/^package: name='\([^']*\)'.*/\1/p"; }
[[ $(package_of "$app") == com.cardfolio.app.sandbox ]]
[[ $(package_of "$test") == com.cardfolio.app.sandbox.test ]]
manifest=$("$aapt" dump xmltree "$test" AndroidManifest.xml)
grep -F 'android:targetPackage(0x01010021)="com.cardfolio.app.sandbox"' <<<"$manifest" >/dev/null
grep -F 'android:name(0x01010003)="com.cardfolio.app.SandboxTestRunner"' <<<"$manifest" >/dev/null
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cert() { bash "$apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
for item in "$app:com.cardfolio.app.sandbox" "$test:com.cardfolio.app.sandbox.test"; do
  apk=${item%%:*}
  package=${item#*:}
  expected=$(cert "$apk")
  [[ -n "$expected" ]]
  if "${adb_cmd[@]}" shell pm list packages | tr -d '\r' | grep -Fx "package:$package" >/dev/null; then
    remote=$("${adb_cmd[@]}" shell pm path "$package" | tr -d '\r' | sed -n 's/^package://p' | head -1)
    [[ -n "$remote" ]]
    "${adb_cmd[@]}" pull "$remote" "$work/installed.apk" >/dev/null
    [[ $(cert "$work/installed.apk") == "$expected" ]] || { echo "Signature mismatch for $package; stopped." >&2; exit 1; }
  fi
done
"${adb_cmd[@]}" install -r "$app"
"${adb_cmd[@]}" install -r -t "$test"
"${adb_cmd[@]}" shell pm list instrumentation | tr -d '\r' | grep -F 'instrumentation:com.cardfolio.app.sandbox.test/com.cardfolio.app.SandboxTestRunner (target=com.cardfolio.app.sandbox)'
