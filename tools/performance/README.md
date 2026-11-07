# PJF110 performance harness

This harness measures the Stack scroll and one-card drag on a connected debug build. It resets the app to a fresh process and the top of the Stack for each sample, re-seeds the order through `PerfFixture`, and verifies the persisted order after every drag. It is exploratory: the measurements are from a debug build and one device, not a release performance conclusion.

## Prerequisites

- Device serial, for example `9a0b93c5`.
- 20 JPEG card images. The 2026-11-07 run used 3600×2400 Lorem Picsum photographs.
- `PerfFixture.kt` copied into the androidTest source set. The fixture is intentionally not compiled into the normal test suite.

## Prepare

```sh
cp tools/performance/PerfFixture.kt app/src/androidTest/java/com/cardfolio/app/
JAVA_HOME=/home/shetty/.gradle/jdks/eclipse_adoptium-17-amd64-linux.2 \
ANDROID_HOME=/home/shetty/Android/Sdk \
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest

adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell mkdir -p /sdcard/Android/data/com.cardfolio.app/files/cardfolio-perf-20261107
adb -s <serial> push <image-directory>/. /sdcard/Android/data/com.cardfolio.app/files/cardfolio-perf-20261107/
```

`PerfFixture.prepare` deletes only entries whose category is `cardfolio-benchmark-20261107`, then imports 20 images and checks the count. Do not use that category for personal entries.

## Measure

```sh
bash tools/performance/measure-pjf110.sh <serial> docs/performance/2026-11-07-rc 3
```

Each run collects `dumpsys gfxinfo` and `dumpsys meminfo` after six Stack swipes and after a single drag. The drag starts on the first visible card, moves one card position, and is accepted only when the persisted order reads `2,1,3…20`. Raw files and the summary are written to the output directory.

## Clean up

```sh
adb -s <serial> shell am instrument -w \
  -e class com.cardfolio.app.PerfFixture#cleanup \
  com.cardfolio.app.test/androidx.test.runner.AndroidJUnitRunner
adb -s <serial> shell rm -rf /sdcard/Android/data/com.cardfolio.app/files/cardfolio-perf-20261107
rm app/src/androidTest/java/com/cardfolio/app/PerfFixture.kt
```

Rebuild the test APK after removing the fixture source so the normal test suite does not include it.
