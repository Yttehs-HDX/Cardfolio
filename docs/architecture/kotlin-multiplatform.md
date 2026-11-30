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

Room schema version 22 and migrations 1 through 22 stay unchanged. Wallet, finance, and Wealthfolio records keep their existing tables and keys. Amounts remain exact minor units. Domain timestamps use epoch milliseconds or `kotlinx.datetime.Instant`. Backup archives keep the `.cardfolio` ZIP container and `CFE1` AES-256-GCM header.

Android XML files under `app/src/androidMain/res` are the source for localized strings and plurals. Run `tools/generate-kmp-resources.py` after changing them. The script copies string resources to `iosMain/composeResources` and generates `ResourceId`, `CardfolioResources`, and platform resource functions. Android keeps its original resource IDs and does not package a second resource copy. iOS uses Compose resource accessors.

## Platform services

`PlatformServices` supplies files, locale formatting, date patterns, image decoding and encoding, hashing, randomness, document streams, version information, and shell actions. Android implementations preserve WebP output, EXIF orientation, Android Keystore credential payloads, DataStore paths, and locale behavior. iOS implementations use UIKit, Keychain, Foundation, and files under the application document directory.

## Build and verification

Run the Android CI command unchanged:

```sh
./gradlew --no-daemon --build-cache :app:testDebugUnitTest :app:assembleDebug
```

Run all checks available on the current host:

```sh
tools/verify-kmp.sh all
```

The script rejects changes to `.github/workflows/ci.yml`. On Linux it compiles and links the iOS Kotlin targets and reports that `xcodebuild` requires macOS. On macOS it also builds the unsigned simulator app:

```sh
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp \
  -sdk iphonesimulator \
  -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build
```

Tag releases build signed Android APKs with the existing names and mapping paths. They also publish an unsigned device XCFramework and an unsigned simulator app. The default iOS verification path needs no signing secrets.
