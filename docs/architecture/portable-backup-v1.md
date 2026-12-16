# Experimental portable backup v1

The export is a ZIP file with the `.cardfolio` extension. The backup screen can also restore a validated archive; restore replaces the current workspace rather than merging it. Keep independent copies of important data.

```text
cardfolio-backup/
  manifest.json
  data/cards.json
  data/profiles.json
  data/accounts.json
  data/ledger.json
  data/bindings.json
  data/remote.json
  data/preferences.json
  images/<uuid>
```

The manifest has `format: "cardfolio-backup"`, `version: 1`, `appVersion`, `createdAt` (Unix milliseconds), `schemaVersion`, record `counts`, and a `files` map. Each file map entry contains the uncompressed byte `size` and `sha256`. The manifest does not hash itself. SHA-256 detects accidental changes; it does not authenticate the archive.

Archives are **unencrypted by default** and may contain sensitive financial information. The backup screen can wrap the whole plaintext ZIP in an optional encrypted container; see [Encryption](#encryption).

The data files are JSON objects containing arrays. Cards have `entries` and `faces`; a face's `image` is an archive UUID, not a device path. Each face also carries `showAccountName`, `showAmount` and the normalized positions `accountNameX`, `accountNameY`, `amountX`, `amountY` (0 is the left/top edge, 1 is the right/bottom edge). Profiles have `profiles` and `memberships`, including position, visibility, balance-display flags and the optional card-level `displayCurrency`. One membership may have several local or remote account bindings, so `bindings` and `remote.bindings` are keyed by account as well as profile/entry/connection. Accounts, ledger and bindings carry manual accounts, snapshots, transactions and card-account links. Remote metadata carries connections, cached accounts, selections and card bindings. Preferences include only the selected profile, the hide-balances flag and the optional primary currency. Passwords, tokens, cookies, FX cache and Keystore keys are not read into the export.

The current exporter writes schema 23. The importer accepts schemas 10 through 23. Schema 23 stores exclusions separately for manual and remote accounts. For schemas 21 and 22, an account is excluded only if every card bound to it had `includeInTotal` turned off. Earlier backups include all accounts by default. Memberships from schema 19 and earlier have no `supportedCurrencies` list. `preferences.json` carries an optional `primaryCurrency`, absent from older archives. Card entries carry an optional `network` and an optional `tiers` map from network name to the tier selected for that network; schema 17 archives carry the legacy single `tier`, which is assigned to the first network, and schema 16 and older archives restore both as absent. A schema 10 face has no overlay fields, so both labels are enabled and both positions use the bottom-left/bottom-right defaults; schema 10/11 memberships have no `displayCurrency`; schema 13 and older faces get the default 1.0 overlay text scale and no custom color; schema 15 and older archives reuse that single scale for the account name, while schema 16 stores a separate account-name scale. These record contracts are still experimental. The archive parser rejects duplicate or unexpected paths, duplicate fields, unsupported container versions, invalid hashes, malformed UTF-8, unpaired Unicode surrogates, ZIP64, comments and multi-disk archives. Limits include 600 MiB compressed, 512 MiB uncompressed, 128 MiB per image, 16 MiB per JSON file, 10,000 rows per table, 50,000 rows total, 1 MiB per text value and 8 MiB of total decoded text. These limits can reject a valid larger wallet.

The remote URL policy rejects credentials, query strings and fragments, and accepts only root, `/mcp`, `/wealthfolio`, and `/wealthfolio/mcp` paths (including `/wealthfolio/`). Other valid reverse-proxy paths fail the whole export instead of silently dropping metadata. Remote cache currency strings are preserved; manual ledger currencies must be supported ISO currencies. On Android 9 and later, PNG chunks and checksums are checked and other images are decoded with Android's partial-image rejection. Android 8 uses the PNG structural check plus a sampled `BitmapFactory` decode; that fallback rejects undecodable files but cannot detect every truncated non-PNG stream the way `ImageDecoder` can. No decoder proves that every byte of every format is valid.

Export prepares and validates a private snapshot before invoking the system's create-document picker. The destination is checked for existing content and read back after writing; a provider that does not permit those checks is rejected. Failed provider writes can leave an incomplete external document. The app does not delete it automatically.

## Encryption

Encryption is optional and selected per export. The entire plaintext ZIP is encrypted as one stream, so the manifest, counts, record files and image bytes are all confidential. The file header is:

```text
"CFE1" | version(1) | PBKDF2 iterations(4, big-endian)
salt length(1) | salt | nonce length(1) | nonce | AES-256-GCM ciphertext + 128-bit tag
```

The key is derived with PBKDF2-HMAC-SHA256 from the user password, a fresh 16-byte salt and 210,000 iterations. A fresh 12-byte nonce is generated per export. The header bytes are authenticated as AES-GCM additional data. The password is never stored in the archive, app preferences or logs; losing it makes the archive unrecoverable. A wrong password, truncated ciphertext or modified header/tag fails closed and the temporary output is deleted. The plaintext container keeps its existing 600 MiB bound; the encrypted file may exceed it by the 55-byte header/tag, so the transfer path allows 64 KiB of overhead.

The exporter builds and validates the plaintext archive, encrypts it, then decrypts the result to a private temporary file and runs the normal container/record/image preview before offering it for saving. Import detects the `CFE1` header, asks for the password, decrypts to a private temporary file and runs the same preview. The staged plaintext and ciphertext are removed when the backup screen closes or the ViewModel is cleared; restored data does not retain the archive.

Unencrypted v1 archives remain readable and do not prompt for a password.

## Restore

The backup screen stages a selected document into private cache, validates the container, parses the bounded records, checks references and currencies, and decodes every referenced image before showing the preview counts. Restoring asks for explicit confirmation and then:

1. Chooses unique card-face destinations and atomically writes an fsynced restore journal naming the staged and replaced images, replaced connection IDs, both the restored and previous preferences, and a full-row fingerprint of the non-remote tables.
2. Copies each referenced image to its journaled destination and syncs it.
3. Writes `currentProfile` and `hideBalances` to DataStore. A failure aborts the restore before any database row changes; staged images are deleted and the journal is cleared.
4. Replaces every row in the existing `wallet.db` in one Room transaction: delete all tables, insert the archive rows with re-keyed remote connection IDs, and run `PRAGMA foreign_key_check`. A transaction failure rolls the previous preferences back.
5. Deletes replaced card-face files that the current database no longer references, removes credentials for replaced remote connections, and clears the journal.

On the next app start, a surviving journal finishes the restore. Cleanup is driven by the current database, so it is safe whether or not the transaction committed: unreferenced staged files are deleted and credentials for connections that no longer exist are removed. If the non-remote tables still match the journaled archive fingerprint, the restored preferences are applied; otherwise the previous preferences are restored. The journal is removed only after every step succeeds, so a failed cleanup or preference write is retried on the next start.

A failure before the transaction leaves the previous rows intact and restores the previous preferences. If the journal cannot be cleared after a committed restore, the UI reports that cleanup or preferences will be retried on the next start. Restored remote connections never contain credentials and must be authenticated again.

Image reads pin the card-face directory and reject symlinks, hard links and non-regular files. They compare the opened file's identity and streaming hashes before and after archiving. This can reject a nonstandard image store rather than export an unverified file.
