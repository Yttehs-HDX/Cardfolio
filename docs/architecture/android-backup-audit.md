# Android backup audit

Cardfolio's manifest sets `android:allowBackup="false"` and does not specify `android:fullBackupContent`. For Android 12 and later, `android:dataExtractionRules` excludes `wealthfolio_secrets.xml` from cloud backup and device transfer. The PJF110 backup manager reported disabled during the incident investigation; this is not a check of every vendor or cloud backup.

Android documents that on some Android 12 and later devices `allowBackup=false` disables cloud backup but may not disable device-to-device transfer. Before these rules were added, there was no explicit exclusion for Cardfolio's `wealthfolio_secrets` preferences in that transfer path. Those preferences hold ciphertext, and the encryption key is in Android Keystore. The key is scoped to the application UID and cannot be treated as a portable credential. A copied ciphertext without its original key is not a working login. Remote connections must be authenticated again after migration. The exclusion has not been tested with vendor-specific transfer software.

The rules do not configure Android 16 QPR2 cross-platform transfers. Their behavior and credential exclusion have not been verified.

Google documents a 25 MB per-app quota for standard cloud Auto Backup, so card images may exceed it. A transfer or restore is not guaranteed. Cardfolio's portable export is experimental, and no user-facing restore is available. Do not rely on either system backup or the archive code as a recovery plan.

References: [Android Auto Backup](https://developer.android.com/identity/data/autobackup) and [Android Keystore architecture](https://source.android.com/docs/security/features/keystore).
