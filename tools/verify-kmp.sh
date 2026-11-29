#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

expected_ci_hash="cceb775802b3e547115628e290c2e002b96b73b8095ecf33ba502baca1ef1fe0"
actual_ci_hash="$(sha256sum .github/workflows/ci.yml | cut -d' ' -f1)"
if [[ "$actual_ci_hash" != "$expected_ci_hash" ]]; then
  echo "CI workflow changed. Expected $expected_ci_hash, got $actual_ci_hash." >&2
  exit 1
fi

if [[ -z "${JAVA_HOME:-}" ]] || ! command -v java >/dev/null 2>&1; then
  if command -v nix >/dev/null 2>&1; then
    export JAVA_HOME="$(nix build nixpkgs#jdk17 --no-link --print-out-paths | tail -1)"
    export PATH="$JAVA_HOME/bin:$PATH"
  else
    echo "JDK 17 is required." >&2
    exit 1
  fi
fi

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

case "${1:-all}" in
  android)
    ./gradlew --no-daemon --build-cache :app:testDebugUnitTest :app:assembleDebug
    ;;
  ios)
    ./gradlew --no-daemon --build-cache \
      :app:compileKotlinIosArm64 \
      :app:compileKotlinIosSimulatorArm64 \
      :app:linkDebugFrameworkIosSimulatorArm64 \
      :app:assembleCardfolioDebugXCFramework
    if command -v xcodebuild >/dev/null 2>&1; then
      xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
        -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
        -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
    else
      echo "xcodebuild is unavailable. Simulator app build requires macOS."
    fi
    ;;
  all)
    "$0" android
    "$0" ios
    ;;
  *)
    echo "Usage: $0 [android|ios|all]" >&2
    exit 2
    ;;
esac
