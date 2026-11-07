# Data safety verification

## Status

Portable backup and restore are not implemented. The archive and export code are disconnected prototypes. Preference capture is not atomic with Room, image validity is not checked, and crash-safe restore has not been built. Do not use the prototypes to protect or migrate user data.

## Isolation on an emulator

A new temporary Android 37.1 emulator ran the debug app and sandbox side by side. `pm list packages -U` reported UID 10229 for `com.cardfolio.app`, 10230 for `com.cardfolio.app.sandbox`, and 10231 for its instrumentation APK. The installed instrumentation named the sandbox as its target. A sandbox process attempting to read a production-package test file received `Permission denied`.

Before and after the sandbox test suite, SHA-256 values matched for the emulator production package's `wallet.db`, `wallet.db-wal`, and synthetic files in its image, DataStore, and shared preferences directories. This is evidence about the disposable emulator only, not the contents of a real device. The suite result is in [the captured output](../diagnostics/2026-11-08-sandbox-suite.txt). It includes migration tests and three export-prototype tests, but does not test backup restoration or process-death recovery. This run preceded the addition of the PJF110-only test variant and later script hardening. The later emulator script changes were checked with mocked ADB tests, not a new emulator run.

An earlier run had nine failures because the sandbox variant omitted the Compose test activity dependency. A subsequent run had one timing failure in an account screen assertion. After the test was changed to wait until the account name was actually displayed, the captured run passed. One further attempt was killed before tests started; Android's process exit record reported `LOW_MEMORY`. No app data was cleared to retry.

`tools/testing/install-sandbox.sh` and `run-sandbox-tests.sh` require an explicit emulator. The runner checks four locations for existing database, preference, DataStore, or card-face data and rejects read failures. This is a narrow predicate, not proof that every possible private file is absent. The scripts do not clear or uninstall apps. The device-specific path installs a different, new package, and `-R` asks the package manager to reject an existing one. The actual same-package rejection behavior has not been tested on PJF110.

## PJF110

Read-only package inspection showed the existing production app and sandbox with different UIDs and private paths. The production app's reported install and update times remained unchanged. This does not compare its database or image contents. The separate `com.cardfolio.app.safetycheck` and its test APK were installed for the user-requested real-device test. No existing app was uninstalled or cleared. The manufacturer installer and app-launch prompts required confirmation for the new test packages. The new packages and their app-launch permission remain on the phone.

The separate real-device test suite passed 75 tests. [Captured output](../diagnostics/2026-11-08-pjf110-safetycheck-suite.txt) includes the export-prototype tests. This is not an export-and-restore acceptance test because Cardfolio has no user-facing backup or restore yet.
