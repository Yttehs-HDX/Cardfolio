# Data safety verification

## Status

Portable backup and restore are not implemented. The archive and export code are disconnected prototypes. Preference capture is not atomic with Room, image validity is not checked, and crash-safe restore has not been built. Do not use the prototypes to protect or migrate user data.

## Isolation on an emulator

A new temporary Android 37.1 emulator ran the debug app and sandbox side by side. `pm list packages -U` reported UID 10229 for `com.cardfolio.app`, 10230 for `com.cardfolio.app.sandbox`, and 10231 for its instrumentation APK. The installed instrumentation named the sandbox as its target. A sandbox process attempting to read a production-package test file received `Permission denied`.

In an earlier emulator run, [SHA-256 values](../diagnostics/2026-11-08-emulator-production-hashes.txt) matched before and after the suite for the production package's `wallet.db`, `wallet.db-wal`, and synthetic files in its image, DataStore, and shared preferences directories. That run had one failing UI assertion. A later run passed 75 tests, as shown in [the captured output](../diagnostics/2026-11-08-sandbox-suite.txt), but its post-run file hashes were not captured before the emulator was stopped. These results concern disposable emulators, not real-device data. The tests do not cover backup restoration or process-death recovery. The passing run preceded the addition of the PJF110-only test variant and later script hardening. The later emulator script changes were checked with mocked ADB tests, not a new emulator run.

An earlier run had nine failures because the sandbox variant omitted the Compose test activity dependency. A subsequent run had one timing failure in an account screen assertion. After the test was changed to wait until the account name was actually displayed, the captured run passed. One further attempt was killed before tests started; Android's process exit record reported `LOW_MEMORY`. No app data was cleared to retry.

`tools/testing/install-sandbox.sh` and `run-sandbox-tests.sh` require an explicit emulator. The runner checks four locations for existing database, preference, DataStore, or card-face data and rejects read failures. This is a narrow predicate, not proof that every possible private file is absent. The scripts do not clear or uninstall apps. The device-specific path installs a different, new package, and `-R` asks the package manager to reject an existing one. The actual same-package rejection behavior has not been tested on PJF110.

## PJF110

Read-only package inspection showed the existing production app and sandbox with different UIDs and private paths. The production app's reported install and update times remained unchanged. [Package inspection after the suite](../diagnostics/2026-11-08-pjf110-packages.txt) lists the installed UIDs and instrumentation target. This does not compare the production database or image contents. The separate `com.cardfolio.app.safetycheck` and its test APK were installed for the user-requested real-device test. No existing app was uninstalled or cleared. The manufacturer installer and app-launch prompts required confirmation for the new test packages. The new packages and their app-launch permission remain on the phone.

The separate real-device test suite passed 75 tests. [Captured output](../diagnostics/2026-11-08-pjf110-safetycheck-suite.txt) includes the export-prototype tests. This is not an export-and-restore acceptance test because Cardfolio has no user-facing backup or restore yet.

Six further [scoped prototype restore tests](../diagnostics/2026-11-08-pjf110-restore-prototype.txt) passed on PJF110. They used new test databases, image files, and synthetic preferences. The test application retained those new artifacts. The test application's existing wallet database and credential preferences had matching [hashes before and after](../diagnostics/2026-11-08-pjf110-test-app-hashes.txt). These hashes do not inspect or establish the state of the production app's data.
