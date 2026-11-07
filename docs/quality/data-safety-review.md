# Independent data safety review

An independent read-only review covered the test isolation changes and the disconnected backup prototypes. It did not perform device operations. The separate verification report records the executed tests.

## Critical

No confirmed issue was found in a production entry point. There is no complete portable backup or restore entry point to review.

## High

- The prototype accepts preferences outside the Room transaction. A concurrent Profile change can produce a snapshot whose selected Profile is missing or stale. See `PortableSnapshotExporter.kt` around lines 61 and 93.
- The prototype checks image presence but does not verify that image bytes decode. A corrupted card face can pass container hashing. See `PortableSnapshotExporter.kt` around lines 70 and 100.
- Restore can leave new images or a database after interruption or failure, and its row and text limits are lower than the exporter's limits. See `PortableRestorePrototype.kt` around lines 30, 86 and 303.

These issues remain open. The prototype is not connected to the UI and must not be used as a backup.

## Medium

- Text and row size checks occur after allocating the string or serialized row, so they do not bound peak allocation.
- The URL whitelist rejects otherwise valid Wealthfolio subpaths.
- Compression and archive revalidation hold a Room transaction; cancellation and concurrent write behavior have not been verified.
- Remote IDs are remapped during prototype restoration, but concurrent writes to the credential namespace have not been tested.
- Android system transfer exclusion rules have not been tested against vendor-specific transfer software or Android cross-platform transfer.
- After a cancelled or failed image save, an unreferenced file may remain. Sudden power loss and file/directory sync durability have not been tested.
- Editor behavior when an Activity is recreated during an in-flight save has not been tested.

## Low

No additional confirmed low-severity issue was reported.

The reviewer identified and rechecked fixes for the emulator's stale-test-APK risk, the physical install replacement flag, and physical test APK identity. The physical package manager's same-package `-R` rejection was not independently exercised.

The reviewer also examined stale card saves, account-card cancellation, saved editor state, and asynchronous editor callbacks. The fixes use database snapshot checks, retain images when a transaction outcome is ambiguous, isolate editing sessions, and avoid closing a later session when an earlier save finishes. Targeted real-device tests are recorded separately; malformed restored editor state and Activity recreation during a save were not directly exercised.
