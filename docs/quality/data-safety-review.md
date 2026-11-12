# Independent data safety review

A separate read-only review examined the isolated test paths, experimental export and preview, and a proposed workspace activation design. The reviewer did not operate the device. Test evidence is in [data safety verification](data-safety-verification.md).

> **Status update 2026-11-12.** The findings below describe the pre-integration prototype and are retained as history. Restore into the current workspace is now implemented and wired to the backup screen: it stages a private copy, validates the container and images, writes a durable restore journal, replaces rows in one Room transaction, and completes or rolls back preferences on the next start. Backup export now supports optional AES-256-GCM encryption. Android 8 image validation now uses a sampled `BitmapFactory` fallback instead of rejecting every wallet with images. The remote-URL path allowlist remains an intentional fail-closed policy.

## Critical

No confirmed Critical issue was found in the current app entry points.

## High

- Restore into an application workspace is not implemented. A proposed workspace switch was not integrated: checking a path and later opening it through Room, DataStore or an image reader does not pin the same directory identity. Replacement between those steps could expose different data or create an empty database. The prototype also requires Android crash and process-restart testing.
- Export fails closed for valid remote URLs outside the explicit safe path allowlist. This avoids silently dropping connection metadata or exporting arbitrary path-embedded secrets, but prevents complete export for some valid configurations.
- The image validation used by export and preview requires Android 9 or later. A wallet with images cannot be exported by this implementation on Android 8.

These issues prevent treating portable backup and restore as a production migration or recovery solution.

## Medium

- PNG structure and CRC are checked, and Android's decoder rejects reported partial images. This is not a proof that every byte of every accepted image format is valid.
- A failed or interrupted provider write can leave a partial external file. The app reports failure and does not delete the chosen document.
- Crash or cancellation can leave private temporary archives, unreferenced images or credentials. No automatic cleanup is provided for resources whose commit outcome is ambiguous.
- Large exports hold the snapshot coordinator and a Room transaction while writing and checking the archive; responsiveness, disk exhaustion and process death need broader testing.
- System transfer exclusion rules have not been verified against vendor-specific transfer software or Android cross-platform transfer.
- Editor behavior when an Activity is recreated during an in-flight save has not been tested.

## Resolved during this work

The reviewer identified a stale export remaining available after leaving the backup screen. The screen now discards the staged archive on exit and shows its preparation time. A Room commit followed by cancellation could also delete the newly saved MCP credential; the fix retains it when the outcome is uncertain. Profile and remote-connection deletion now remove credentials after database commit, so a rollback does not erase credentials still in use. Scoped tests use only synthetic credentials. A failed post-commit credential deletion can leave an orphan and report an error after the database deletion has succeeded.

Preference capture and image replacement now share a coordinator with export; a real-device test checks a concurrent write. PNG truncation accepted by Android's decoder was reproduced and a structural check added. Remote cached currencies are preserved as remote metadata rather than being restricted to ISO manual-ledger currencies.

Export now pins the checked image directory, rejects non-regular and linked images, and checks the same file's identity and SHA-256 through the archive read. Scoped tests reproduce directory and file replacement and same-size mutation. This does not resolve the separate path identity risks in the unintegrated restore activation design.

The physical package manager's same-package `-R` rejection, sudden power loss, complete image-format validity and full-suite execution on the final APK remain unverified.

## In-place recovery experiment

Independent review of the disabled experiment at `ff55110` found two unresolved High issues. The existing database pathname is checked before Room opens it separately, so the opened database is not bound to the checked file identity. Restored image records retain absolute paths that can be replaced between pinned-directory validation, transaction commit and later reads. The injected-storage tests passed on PJF110, but do not remove either race or validate the startup recovery gate. The experiment remains off the main branch and must not be enabled as a recovery path.
