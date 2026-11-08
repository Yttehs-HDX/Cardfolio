# Restore activation and residual risks

Restore now activates data by replacing rows in the current `wallet.db` inside one Room transaction. This avoids replacing the database file while Room instances are open and avoids directory-switch races.

Order:

1. Stage and fully validate the archive, records, references, currencies, and images.
2. Copy referenced images to new app-private files and sync them.
3. In one transaction, delete every table, insert the archive rows, and check foreign keys.
4. After the commit, delete replaced images that are no longer referenced, remove credentials for replaced remote connections, and apply preferences.

The previous rows remain intact if validation, image copying, or the transaction fails. Images created for a failed attempt are deleted best-effort.

Residual evidence gaps:

- Process death at each boundary is not fault-injected. A death after the commit can leave old images or credentials; a death during image copying can leave unreferenced files.
- The preference write is not part of the Room transaction. A failure or death after the commit can leave the previous current-profile selection; the UI falls back to the default profile.
- Concurrent writers are serialized by `DataSafetyCoordinator`, but the restore screen is the only guarded entry point; other future writers must use the same lock.
- Out-of-space behavior is not fault-injected. The database transaction is expected to roll back, but image staging and cleanup behavior under a full disk remains unverified.
- The parser limits and URL, currency, and remote-reference checks can reject otherwise valid archives.
- Restored remote connections carry no credentials and must be re-authenticated.

Restore is destructive by design and requires explicit confirmation. It replaces rather than merges.
