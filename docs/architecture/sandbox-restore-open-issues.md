# Restore activation and residual risks

Restore activates data by replacing rows in the current `wallet.db` inside one Room transaction. This avoids replacing the database file while Room instances are open and avoids directory-switch races.

Order:

1. Stage and fully validate the archive, records, references, currencies, and images.
2. Choose unique card-face destinations and atomically write an fsynced journal with the staged and replaced image paths, replaced connection IDs, restored and previous preferences, and a full-row fingerprint of the non-remote tables.
3. Copy referenced images to their journaled destinations and sync them.
4. Write the restored preferences. A failure aborts here, before any row changes.
5. In one transaction, delete every table, insert the archive rows, and check foreign keys. A failure rolls the previous preferences back.
6. Delete replaced images that are no longer referenced, remove credentials for replaced connections, and clear the journal.

The previous rows remain intact and the previous preferences are restored if validation, preference writing, image copying, or the transaction fails. Staged images are deleted best-effort.

## Interrupted restores

A journal left by process death is completed on the next app start before the profile list is shown:

- Cleanup uses the current database as the authority. Any journaled image the database does not reference is deleted; old images stay when the transaction did not commit.
- Credentials are removed only for replaced connection IDs that no longer exist in the database.
- If the non-remote tables match the journal's full-row fingerprint, which includes resolved image paths, the restored preferences are applied. Otherwise the previous preferences are restored, undoing a preference write that happened before a crash without a commit.
- The journal is cleared only after every step succeeds. A failed preference, file deletion, or credential deletion is retried on the next start.

The preference write is still outside the Room transaction, but it now happens before the commit and is journaled with its previous value. A failure to write it aborts the restore without touching data; a transaction failure rolls it back; a crash between the write and the commit restores the previous preferences on the next start. In the last case the app may briefly use the restored profile selection with the old data before recovery runs.

Residual evidence gaps:

- The journal itself is a single app-private file. A crash during its atomic replacement leaves either the previous journal or none, but a corrupt file or persistent disk failure prevents automatic recovery and requires removing or retrying it manually.
- Staging files in the cache directory can remain after a crash; they contain no database state and are removed by the next restore or by cache eviction.
- Out-of-space behavior is not fault-injected. The database transaction is expected to roll back, but image staging and journal writes under a full disk remain unverified.
- Concurrent writers are serialized by `DataSafetyCoordinator`, but startup recovery, the restore screen, and future writers must all use the same lock.
- The parser limits and URL, currency, and remote-reference checks can reject otherwise valid archives.
- Restored remote connections carry no credentials and must be re-authenticated.

Restore is destructive by design and requires explicit confirmation. It replaces rather than merges.
