# Kotlin Multiplatform architecture

Cardfolio uses one `:app` Kotlin Multiplatform module. The module keeps the Android application task names and adds `iosArm64` and `iosSimulatorArm64` framework targets.

## Source sets

| Source set | Owns |
|---|---|
| `commonMain` | Compose UI, ViewModels, domain rules, Room entities and DAOs, repositories, backup format, Ktor clients, Coil image loading, and resource references |
| `androidMain` | Android activity and application, manifests, launcher resources, Keystore credentials, Android image codecs, JCA crypto, ZIP, locale, and document pickers |
| `iosMain` | UIKit image codecs, Keychain credentials, Foundation formatting, CommonCrypto, ZIP, document pickers, and the Compose view controller |
| `androidUnitTest` | Existing Android unit tests and Android platform integration tests |
| `androidTest` | Existing instrumented behavior, migration, persistence, and UI tests |
| `commonTest` | Tests for uncertain shared boundaries only |

`AppScope` owns the Room database, DataStore settings, credential store, platform services, and coroutine scope. Android and iOS construct one scope and pass it to `CardfolioApp`. Screens and ViewModels do not receive Android `Context` or `Application`.

## Shared data

Room schema 23 adds separate tables for manual and remote accounts excluded from the wallet total. The migration retains all existing tables and keys. Amounts remain exact minor units. Domain timestamps use epoch milliseconds or `kotlinx.datetime.Instant`. Backup archives keep the `.cardfolio` ZIP container and `CFE1` AES-256-GCM header.

Android XML files under `app/src/androidMain/res` are the source for localized strings and plurals. Run `tools/generate-kmp-resources.py` after changing them. The script copies string resources to `iosMain/composeResources` and generates `ResourceId`, `CardfolioResources`, and platform resource functions. Android keeps its original resource IDs and does not package a second resource copy. iOS uses Compose resource accessors.

## Platform services

`PlatformServices` supplies files, locale formatting, date patterns, image decoding and encoding, hashing, randomness, document streams, version information, and shell actions. Android implementations preserve WebP output, EXIF orientation, Android Keystore credential payloads, DataStore paths, and locale behavior. iOS implementations use UIKit, Keychain, Foundation, and files under the application document directory.

## Build and verification

The build is pinned so a clean clone behaves the same on every machine:
Gradle 8.11.1, Kotlin/KSP 2.2.21, Compose Multiplatform 1.9.3, Room 2.7.2 and
JDK toolchain 17. The toolchain resolver in `settings.gradle.kts` downloads
JDK 17 when the machine does not have it. An Android SDK (platform 36) is
still required for the `:app` Android target; `ANDROID_HOME` or
`local.properties` supplies it. iOS compilation additionally needs macOS and
Xcode.

Run the Android CI command unchanged:

```sh
./gradlew --no-daemon --build-cache :app:testDebugUnitTest :app:assembleDebug
```

The iOS app target excludes `x86_64` for the simulator SDK because the module
only declares `iosSimulatorArm64`; the Swift module is named `iosApp` so the
`Cardfolio` import resolves to the Kotlin framework. Both settings live in
`iosApp/iosApp.xcodeproj/project.pbxproj`, not in a developer-specific file.
Xcode 27 no longer ships `Simulator.app`; use DeviceHub for the device window.

Compile the iOS targets from any macOS checkout:

```sh
./gradlew --no-daemon :app:compileKotlinIosArm64 :app:compileKotlinIosSimulatorArm64
```

Run all checks available on the current host:

```sh
tools/verify-kmp.sh all
```

`tools/verify-portability.py` is the shared-source rule table: `commonMain`
may not import `android`/`java`/`androidx.sqlite.db`, call JVM-only APIs
(`Dispatchers.IO`, `System.currentTimeMillis`, `synchronized`, `sortedMapOf`,
`javaClass`, ...), and `iosMain` may not use `$0`-style lambda parameters or
Apple-only package names that do not exist on the pinned Kotlin version. Add a
rule there whenever a call site is fixed; CI runs the same check on Ubuntu and
compiles both iOS targets on a macOS runner, so a non-portable change fails
before it reaches another machine's checkout.

The script rejects changes to `.github/workflows/ci.yml`. On Linux it compiles and links the iOS Kotlin targets and reports that `xcodebuild` requires macOS. On macOS it also builds the unsigned simulator app:

```sh
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -sdk iphonesimulator \
  -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
```

Tag releases publish signed Android APKs, a device IPA for re-signing, an unsigned device XCFramework, and an unsigned simulator app. CI builds the device app without Apple signing credentials. It applies a local ad-hoc signature only to embedded frameworks, if present, for AltSign compatibility. The static Cardfolio framework is linked into the executable, so it is not signed separately. Users re-sign the IPA before installing it on a device.
