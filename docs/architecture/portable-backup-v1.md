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

The manifest has `format: "cardfolio-backup"`, `version: 1`, `appVersion`, `createdAt` (Unix milliseconds), `schemaVersion`, record `counts`, and a `files` map. Each file map entry contains the uncompressed byte `size` and `sha256`. The manifest does not hash itself. SHA-256 detects accidental changes; it does not authenticate the archive. The file is **not encrypted** and may contain sensitive financial information.

The data files are JSON objects containing arrays. Cards have `entries` and `faces`; a face's `image` is an archive UUID, not a device path. Profiles have `profiles` and `memberships`, including position, visibility and balance-display flags. Accounts, ledger and bindings carry manual accounts, snapshots, transactions and card-account links. Remote metadata carries connections, cached accounts, selections and card bindings. Preferences include only the selected profile and the hide-balances flag. Passwords, tokens, cookies and Keystore keys are not read into the export.

The current importer requires schema 10 and the exact fields understood by its parser; these record contracts are still experimental. The archive parser rejects duplicate or unexpected paths, duplicate fields, unsupported container versions, invalid hashes, malformed UTF-8, unpaired Unicode surrogates, ZIP64, comments and multi-disk archives. Limits include 600 MiB compressed, 512 MiB uncompressed, 128 MiB per image, 16 MiB per JSON file, 10,000 rows per table, 50,000 rows total, 1 MiB per text value and 8 MiB of total decoded text. These limits can reject a valid larger wallet.

The remote URL policy rejects credentials, query strings and fragments, and accepts only root, `/mcp`, `/wealthfolio`, and `/wealthfolio/mcp` paths (including `/wealthfolio/`). Other valid reverse-proxy paths fail the whole export instead of silently dropping metadata. Remote cache currency strings are preserved; manual ledger currencies must be supported ISO currencies. Image validation currently requires Android 9 or later when an image is present. PNG chunks and checksums are checked; other images are decoded with Android's partial-image rejection, which is not a proof that every byte of every format is valid.

Export prepares and validates a private snapshot before invoking the system's create-document picker. The destination is checked for existing content and read back after writing; a provider that does not permit those checks is rejected. Failed provider writes can leave an incomplete external document. The app does not delete it automatically.

## Restore

The backup screen stages a selected document into private cache, validates the container, parses the bounded records, checks references and currencies, and decodes every referenced image before showing the preview counts. Restoring asks for explicit confirmation and then:

1. Copies each referenced image to a new app-private card-face file and syncs it.
2. Replaces every row in the existing `wallet.db` in one Room transaction: delete all tables, insert the archive rows with re-keyed remote connection IDs, and run `PRAGMA foreign_key_check`.
3. After the commit, deletes replaced card-face files that are no longer referenced and removes credentials for the replaced remote connections.
4. Applies `currentProfile` and `hideBalances` to DataStore.

A failure before or during the transaction leaves the previous rows intact; image files created for the failed attempt are deleted best-effort. A process death can leave unreferenced image files. If the post-commit preference write fails, the data is restored but the current profile may fall back to the default. Restored remote connections never contain credentials and must be authenticated again.

Image reads pin the card-face directory and reject symlinks, hard links and non-regular files. They compare the opened file's identity and streaming hashes before and after archiving. This can reject a nonstandard image store rather than export an unverified file.
