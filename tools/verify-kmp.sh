#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

# Assert what CI must do rather than pinning a file hash: the workflow is
# allowed to evolve, but every clone must keep the Android build, the iOS
# Kotlin compile and the portability gate on a machine-independent path.
grep -q ':app:testDebugUnitTest :app:assembleDebug' .github/workflows/ci.yml \
  || { echo "CI does not run the Android unit tests and debug build." >&2; exit 1; }
grep -q ':app:compileKotlinIosArm64 :app:compileKotlinIosSimulatorArm64' .github/workflows/ci.yml \
  || { echo "CI does not compile both iOS Kotlin targets." >&2; exit 1; }
grep -q 'tools/verify-portability.py' .github/workflows/ci.yml \
  || { echo "CI does not run the portability check." >&2; exit 1; }
tools/generate-kmp-resources.py --check
python3 tools/verify-domain-port.py --self-test
python3 tools/verify-portability.py --self-test
python3 tools/verify-portability.py
python3 - <<'PY'
import pathlib
import re

project = pathlib.Path("iosApp/iosApp.xcodeproj/project.pbxproj").read_text()
definitions = re.findall(r"^\s*([A-Z0-9]{24}) /\*.*?\*/ = \{", project, re.MULTILINE)
if len(definitions) != len(set(definitions)):
    raise SystemExit("Xcode project contains duplicate object IDs")
# isStatic = true means the framework is linked into the executable. Embedding a copy
# would be dead weight, and an Embed phase ordered before Sources cannot see the binary.
if "dstSubfolderSpec = 10;" in project:
    raise SystemExit("Xcode project embeds a static framework")
if "Embed Frameworks" in project:
    raise SystemExit("Xcode project still has an Embed Frameworks phase")
if 'FRAMEWORK_SEARCH_PATHS' not in project or 'build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)' not in project:
    raise SystemExit("Xcode project does not link the framework from the Kotlin/Native output")
if "sourceTree = BUILT_PRODUCTS_DIR; path = Cardfolio.framework" in project:
    raise SystemExit("Xcode project links Cardfolio.framework from the products directory")
if '"-framework",' not in project or 'ESCAPE_CARDFOLIO' in project:
    raise SystemExit("Xcode project does not link Cardfolio through OTHER_LDFLAGS")
if 'ENABLE_USER_SCRIPT_SANDBOXING = NO;' not in project:
    raise SystemExit("Gradle build phase is not exempt from Xcode user script sandboxing")
# Paths must resolve against the real tree, not merely be well-formed identifiers.
root = pathlib.Path("iosApp")
group = re.search(r"/\* iosApp \*/ = \{\s*isa = PBXGroup;(.*?)\};", project, re.S).group(1)
group_path = re.search(r"path = ([^;]+);", group)
if group_path and group_path.group(1).strip() not in ("", "\"iosApp\""):
    raise SystemExit(f"iosApp group adds a path segment: {group_path.group(1).strip()}")
for name in ("iosApp.swift", "Info.plist"):
    if not (root / name).is_file():
        raise SystemExit(f"missing source file: iosApp/{name}")
for info in set(re.findall(r"^\s*INFOPLIST_FILE = ([^;]+);", project, re.MULTILINE)):
    info = info.strip().strip('"')
    if info == "NO":
        continue
    if not (root / info).is_file():
        raise SystemExit(f"INFOPLIST_FILE does not resolve: iosApp/{info}")
if ':app:embedAndSignAppleFrameworkForXcode' not in project:
    raise SystemExit("Xcode build phase does not run embedAndSignAppleFrameworkForXcode")
# KGP resolves the framework through Xcode's FRAMEWORK_SEARCH_PATHS, so the lowercase
# <configuration><sdk> path is produced by the plugin rather than spelled out here.
if "xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)" not in project:
    raise SystemExit("Xcode project does not use the Kotlin/Native framework directory")
# Compose Multiplatform's own Gradle task copies resources into BUILT_PRODUCTS_DIR; the
# packaging step asserts they reached the bundle.
if not re.search(r"Compose Multiplatform syncs resources", pathlib.Path(".github/workflows/release.yml").read_text()):
    raise SystemExit("release workflow does not verify bundled Compose resources")
if not re.search(r"^fun MainViewController\(\): UIViewController", pathlib.Path("app/src/iosMain/kotlin/com/shettydev/cardfolio/MainViewController.kt").read_text(), re.MULTILINE):
    raise SystemExit("iOS MainViewController export is missing")
PY

if [[ -z "${JAVA_HOME:-}" ]] || ! command -v java >/dev/null 2>&1; then
  if command -v nix >/dev/null 2>&1; then
    export JAVA_HOME="$(nix build nixpkgs#jdk17 --no-link --print-out-paths | tail -1)"
    export PATH="$JAVA_HOME/bin:$PATH"
  else
    echo "JDK 17 is required." >&2
    exit 1
  fi
fi
java tools/GenerateCurrencyData.java | cmp - app/src/commonMain/kotlin/com/shettydev/cardfolio/finance/CurrencyCodes.kt

# Plain grep keeps this check dependency-free on stock macOS and CI images.
grep -qE '^  ios:' .github/workflows/release.yml \
  || { echo "Release workflow has no ios job." >&2; exit 1; }
grep -qF '    needs: [version, ios]' .github/workflows/release.yml \
  || { echo "Release job does not depend on the ios job." >&2; exit 1; }
grep -qE '^  badge:' .github/workflows/release.yml \
  || { echo "Release workflow has no badge job." >&2; exit 1; }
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
      :app:linkDebugFrameworkIosArm64
    if command -v xcodebuild >/dev/null 2>&1; then
      # The XCFramework is assembled with xcodebuild from the linked Kotlin/Native framework.
      # xcodebuild refuses to overwrite an existing output, so clear it first.
      rm -rf build/xcframework/Cardfolio.xcframework
      xcodebuild -create-xcframework \
        -framework app/build/bin/iosArm64/debugFramework/Cardfolio.framework \
        -output build/xcframework/Cardfolio.xcframework
      xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
        -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
        -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
      test -f build/ios/Build/Products/Debug-iphonesimulator/Cardfolio.app/Cardfolio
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
