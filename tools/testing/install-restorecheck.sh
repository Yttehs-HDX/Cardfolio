#!/usr/bin/env bash
set -euo pipefail

[[ $# == 1 && "$1" == 9a0b93c5 ]] || { echo 'Expected the explicitly selected PJF110 device serial.' >&2; exit 1; }
sdk=${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}
aapt="$sdk/build-tools/36.0.0/aapt"
apksigner="$sdk/build-tools/36.0.0/apksigner"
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
cert() { bash "$apksigner" verify --print-certs "$1" | sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' | sort; }
app_cert=$(cert "$app")
test_cert=$(cert "$test")
[[ -n "$app_cert" && "$app_cert" == "$test_cert" ]] || { echo 'APK signatures differ; stopped.' >&2; exit 1; }
packages=$("${adb_cmd[@]}" shell pm list packages -u | tr -d '\r')
for package in com.shettydev.cardfolio.restorecheck com.shettydev.cardfolio.restorecheck.test; do
    if grep -Fx "package:$package" <<<"$packages" >/dev/null; then
        echo "$package already exists or has retained data; no installation attempted." >&2
        exit 1
    fi
done
for apk in "$app" "$test"; do
    if ! timeout 90s "${adb_cmd[@]}" install -R -t "$apk"; then
        echo 'Installation did not complete; inspect package state before any further action.' >&2
        exit 1
    fi
done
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
"${adb_cmd[@]}" shell pm list instrumentation | tr -d '\r' | grep -Fx 'instrumentation:com.shettydev.cardfolio.restorecheck.test/com.shettydev.cardfolio.FreshRestoreTestRunner (target=com.shettydev.cardfolio.restorecheck)'
echo 'Fresh isolated packages installed; no existing app was cleared or uninstalled.'
