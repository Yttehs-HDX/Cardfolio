package com.shettydev.cardfolio

import com.benasher44.uuid.uuid4
import androidx.room.ConstructedBy
import androidx.room.RoomDatabaseConstructor
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.AccountSource
import com.shettydev.cardfolio.finance.ProfileSource
import com.shettydev.cardfolio.finance.data.AccountBindingEntity
import com.shettydev.cardfolio.finance.data.BalanceSnapshotEntity
import com.shettydev.cardfolio.finance.data.FinanceDao
import com.shettydev.cardfolio.finance.data.FinancialAccountEntity
import com.shettydev.cardfolio.finance.data.TransactionEntity
import com.shettydev.cardfolio.wealthfolio.RemoteAccountEntity
import com.shettydev.cardfolio.wealthfolio.RemoteBindingEntity
import com.shettydev.cardfolio.wealthfolio.RemoteConnectionEntity
import com.shettydev.cardfolio.wealthfolio.RemoteDao
import com.shettydev.cardfolio.wealthfolio.RemoteSelectionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import com.shettydev.cardfolio.finance.defaultCurrencyCode

@Entity(tableName = "faces")
data class FaceEntity(@PrimaryKey val id: String, val imagePath: String, val fit: String, val ratio: Float, val corner: Int, @ColumnInfo(defaultValue = "1") val zoom: Float = 1f, @ColumnInfo(defaultValue = "0") val offsetX: Float = 0f, @ColumnInfo(defaultValue = "0") val offsetY: Float = 0f, @ColumnInfo(defaultValue = "1") val showAccountName: Boolean = true, @ColumnInfo(defaultValue = "1") val showAmount: Boolean = true, @ColumnInfo(defaultValue = "0") val accountNameX: Float = 0f, @ColumnInfo(defaultValue = "1") val accountNameY: Float = 1f, @ColumnInfo(defaultValue = "1") val amountX: Float = 1f, @ColumnInfo(defaultValue = "1") val amountY: Float = 1f, @ColumnInfo(defaultValue = "1") val overlayTextScale: Float = 1f, val overlayTextColor: Long? = null, @ColumnInfo(defaultValue = "1") val accountNameScale: Float = 1f)
@Entity(tableName = "entries", foreignKeys = [ForeignKey(entity = FaceEntity::class, parentColumns = ["id"], childColumns = ["faceId"], onDelete = ForeignKey.RESTRICT)], indices = [Index("faceId")])
data class EntryEntity(
    @PrimaryKey val id: String,
    val faceId: String,
    val name: String,
    val description: String,
    val category: String,
    @ColumnInfo(defaultValue = "'PAYMENT'") val cardKind: String = CardKind.PAYMENT.name,
    val network: String? = null,
    val tier: String? = null,
    val tiers: String? = null,
    @ColumnInfo(defaultValue = "''") val provider: String = "",
)
@Entity(tableName = "profiles")
data class ProfileEntity(@PrimaryKey val id: String, val name: String, val layout: String, @ColumnInfo(defaultValue = "'MANUAL'") val sourceType: String = ProfileSource.MANUAL.name)
@Entity(tableName = "profile_entries", primaryKeys = ["profileId", "entryId"], foreignKeys = [ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = EntryEntity::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)], indices = [Index("entryId")])
data class ProfileEntry(val profileId: String, val entryId: String, val position: Int, val visible: Boolean = true, @ColumnInfo(defaultValue = "0") val showBalance: Boolean = false, @ColumnInfo(defaultValue = "1") val includeInTotal: Boolean = true, val displayCurrency: String? = null, val supportedCurrencies: String? = null, @ColumnInfo(defaultValue = "0") val spendCurrencyAuto: Boolean = true)
data class DisplayCardRow(@Embedded val entry: EntryEntity, @Embedded(prefix = "face_") val face: FaceEntity, val showBalance: Boolean, val displayCurrency: String? = null, val supportedCurrencies: String? = null, val spendCurrencyAuto: Boolean = true)
@Entity(
    tableName = "account_total_exclusions",
    primaryKeys = ["profileId", "accountId"],
    foreignKeys = [ForeignKey(
        entity = FinancialAccountEntity::class,
        parentColumns = ["profileId", "id"],
        childColumns = ["profileId", "accountId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class AccountTotalExclusionEntity(val profileId: String, val accountId: String)
@Entity(
    tableName = "remote_total_exclusions",
    primaryKeys = ["profileId", "connectionId", "accountId"],
    foreignKeys = [ForeignKey(
        entity = RemoteConnectionEntity::class,
        parentColumns = ["profileId", "id"],
        childColumns = ["profileId", "connectionId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class RemoteTotalExclusionEntity(val profileId: String, val connectionId: String, val accountId: String)
data class LibraryReference(val entryId: String, val count: Int)
internal fun CardFace.toEntity() = FaceEntity(id, imagePath, fit, ratio, corner, zoom, offsetX, offsetY,
    overlay.showAccountName, overlay.showAmount, overlay.accountNameX, overlay.accountNameY, overlay.amountX, overlay.amountY, overlay.textScale, overlay.textColor, overlay.accountNameScale)
internal fun WalletEntry.toEntity() = EntryEntity(id, faceId, name, description, category, cardKind.name, network, null, encodeNetworkTiers(networkTiers), provider)
internal fun DisplayCardRow.toDisplayCard(): DisplayCard {
    val spend = decodeCurrencyCodes(supportedCurrencies)
    // Cards saved before the auto flag existed have no explicit spend list; they follow the
    // balance display currency until the user picks currencies themselves.
    return DisplayCard(entry.toModel(), face.toModel(), displayCurrency, spend, spendCurrencyAuto || spend.isEmpty())
}
internal fun Profile.toEntity() = ProfileEntity(id, name, layout, sourceType.name)
private fun FaceEntity.toModel() = CardFace(id, imagePath, fit, ratio, corner, zoom, offsetX, offsetY,
    CardOverlaySettings(showAccountName, showAmount, accountNameX, accountNameY, amountX, amountY, overlayTextScale, overlayTextColor, accountNameScale))
private fun EntryEntity.toModel(): WalletEntry = WalletEntry(
    id, faceId, name, description, category, CardKind.fromStorage(cardKind), network,
    resolveNetworkTiers(tiers, tier, network), provider,
)
private fun ProfileEntity.toModel() = Profile(id, name, layout, ProfileSource.valueOf(sourceType))

@Dao
abstract class WalletDao {
    @Query("SELECT * FROM profiles WHERE id = :id") abstract fun profile(id: String): Flow<ProfileEntity?>
    @Query("SELECT * FROM profiles ORDER BY name, id") abstract fun profiles(): Flow<List<ProfileEntity>>
    @Query("DELETE FROM profiles WHERE id = :id") abstract suspend fun deleteProfile(id: String): Int
    @Query("SELECT entries.*, profile_entries.showBalance AS showBalance, profile_entries.displayCurrency AS displayCurrency, profile_entries.supportedCurrencies AS supportedCurrencies, profile_entries.spendCurrencyAuto AS spendCurrencyAuto, faces.id AS face_id, faces.imagePath AS face_imagePath, faces.fit AS face_fit, faces.ratio AS face_ratio, faces.corner AS face_corner, faces.zoom AS face_zoom, faces.offsetX AS face_offsetX, faces.offsetY AS face_offsetY, faces.showAccountName AS face_showAccountName, faces.showAmount AS face_showAmount, faces.accountNameX AS face_accountNameX, faces.accountNameY AS face_accountNameY, faces.amountX AS face_amountX, faces.amountY AS face_amountY, faces.overlayTextScale AS face_overlayTextScale, faces.overlayTextColor AS face_overlayTextColor, faces.accountNameScale AS face_accountNameScale FROM profile_entries JOIN entries ON entries.id = profile_entries.entryId JOIN faces ON faces.id = entries.faceId WHERE profile_entries.profileId = :profileId AND profile_entries.visible = 1 ORDER BY profile_entries.position, entries.id") abstract fun cards(profileId: String): Flow<List<DisplayCardRow>>
    @Query("SELECT entries.*, 0 AS showBalance, NULL AS displayCurrency, NULL AS supportedCurrencies, 0 AS spendCurrencyAuto, faces.id AS face_id, faces.imagePath AS face_imagePath, faces.fit AS face_fit, faces.ratio AS face_ratio, faces.corner AS face_corner, faces.zoom AS face_zoom, faces.offsetX AS face_offsetX, faces.offsetY AS face_offsetY, faces.showAccountName AS face_showAccountName, faces.showAmount AS face_showAmount, faces.accountNameX AS face_accountNameX, faces.accountNameY AS face_accountNameY, faces.amountX AS face_amountX, faces.amountY AS face_amountY, faces.overlayTextScale AS face_overlayTextScale, faces.overlayTextColor AS face_overlayTextColor, faces.accountNameScale AS face_accountNameScale FROM entries JOIN faces ON faces.id = entries.faceId ORDER BY entries.name, entries.id")
    abstract fun library(): Flow<List<DisplayCardRow>>
    @Query("SELECT entryId, COUNT(*) AS count FROM profile_entries GROUP BY entryId") abstract fun libraryReferences(): Flow<List<LibraryReference>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertProfile(profile: ProfileEntity)
    @Upsert abstract suspend fun putFace(face: FaceEntity)
    @Upsert abstract suspend fun putEntry(entry: EntryEntity)
    @Upsert abstract suspend fun putMembership(item: ProfileEntry)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertMembership(item: ProfileEntry)
    @Transaction open suspend fun addToProfile(profileId: String, entryId: String) {
        insertMembership(ProfileEntry(profileId, entryId, nextPosition(profileId)))
    }
    @Query("SELECT * FROM account_total_exclusions WHERE profileId = :profileId")
    abstract fun observeLocalTotalExclusions(profileId: String): Flow<List<AccountTotalExclusionEntity>>
    @Query("SELECT * FROM remote_total_exclusions WHERE profileId = :profileId")
    abstract fun observeRemoteTotalExclusions(profileId: String): Flow<List<RemoteTotalExclusionEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertLocalTotalExclusion(exclusion: AccountTotalExclusionEntity)
    @Query("DELETE FROM account_total_exclusions WHERE profileId = :profileId AND accountId = :accountId")
    abstract suspend fun deleteLocalTotalExclusion(profileId: String, accountId: String)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertRemoteTotalExclusion(exclusion: RemoteTotalExclusionEntity)
    @Query("DELETE FROM remote_total_exclusions WHERE profileId = :profileId AND connectionId = :connectionId AND accountId = :accountId")
    abstract suspend fun deleteRemoteTotalExclusion(profileId: String, connectionId: String, accountId: String)
    fun observeExcludedAccounts(profileId: String): Flow<Set<AccountIdentity>> =
        combine(observeLocalTotalExclusions(profileId), observeRemoteTotalExclusions(profileId)) { local, remote ->
            val excluded = mutableSetOf<AccountIdentity>()
            local.forEach { excluded += AccountIdentity(AccountSource.MANUAL, it.profileId, null, it.accountId) }
            remote.forEach { excluded += AccountIdentity(AccountSource.REMOTE, it.profileId, it.connectionId, it.accountId) }
            excluded
        }
    suspend fun setAccountIncluded(identity: AccountIdentity, included: Boolean) {
        when (identity.source) {
            AccountSource.MANUAL -> if (included) {
                deleteLocalTotalExclusion(identity.profileId, identity.accountId)
            } else {
                insertLocalTotalExclusion(AccountTotalExclusionEntity(identity.profileId, identity.accountId))
            }
            AccountSource.REMOTE -> {
                val connectionId = requireNotNull(identity.connectionId) { "Remote account identity requires connectionId" }
                if (included) {
                    deleteRemoteTotalExclusion(identity.profileId, connectionId, identity.accountId)
                } else {
                    insertRemoteTotalExclusion(RemoteTotalExclusionEntity(identity.profileId, connectionId, identity.accountId))
                }
            }
        }
    }
    @Query("UPDATE profile_entries SET displayCurrency = :currency WHERE profileId = :profileId AND entryId = :entryId") abstract suspend fun setDisplayCurrency(profileId: String, entryId: String, currency: String?)
    @Query("SELECT displayCurrency FROM profile_entries WHERE profileId = :profileId AND entryId = :entryId") abstract suspend fun displayCurrency(profileId: String, entryId: String): String?
    @Query("UPDATE profile_entries SET supportedCurrencies = :currencies, spendCurrencyAuto = :auto WHERE profileId = :profileId AND entryId = :entryId") abstract suspend fun setSupportedCurrencies(profileId: String, entryId: String, currencies: String?, auto: Boolean)
    @Query("SELECT supportedCurrencies FROM profile_entries WHERE profileId = :profileId AND entryId = :entryId") abstract suspend fun supportedCurrencies(profileId: String, entryId: String): String?
    @Query("UPDATE profiles SET layout = :layout WHERE id = :profileId") abstract suspend fun setLayout(profileId: String, layout: String)
    @Query("UPDATE profiles SET name = :name WHERE id = :profileId") abstract suspend fun renameProfile(profileId: String, name: String)
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM profile_entries WHERE profileId = :profileId") abstract suspend fun nextPosition(profileId: String): Int
    @Query("DELETE FROM entries WHERE id = :id") abstract suspend fun deleteEntry(id: String)
    @Query("SELECT * FROM entries WHERE id = :id") abstract suspend fun entryById(id: String): EntryEntity?
    @Query("SELECT faces.* FROM faces JOIN entries ON faces.id = entries.faceId WHERE entries.id = :id") abstract suspend fun faceForEntry(id: String): FaceEntity?
    @Query("DELETE FROM faces WHERE id = :id AND NOT EXISTS (SELECT 1 FROM entries WHERE faceId = :id)") abstract suspend fun deleteUnusedFace(id: String): Int
    @Query("SELECT COUNT(*) FROM faces WHERE imagePath = :path") abstract suspend fun imageReferences(path: String): Int
    @Query("SELECT DISTINCT imagePath FROM faces") abstract suspend fun imagePaths(): List<String>
    @Query("DELETE FROM account_bindings WHERE entryId = :entryId") abstract suspend fun deleteAccountBindings(entryId: String)
    @Query("DELETE FROM profile_entries WHERE entryId = :entryId") abstract suspend fun deleteMemberships(entryId: String)
    @Query("DELETE FROM profile_entries WHERE profileId = :profileId AND entryId = :entryId")
    abstract suspend fun removeFromProfile(profileId: String, entryId: String)
    @Transaction open suspend fun permanentlyRemove(id: String): String? {
        val face = faceForEntry(id) ?: return null
        deleteAccountBindings(id)
        deleteMemberships(id)
        deleteEntry(id)
        val unused = deleteUnusedFace(face.id) == 1
        return if (unused && face.imagePath.isNotBlank() && imageReferences(face.imagePath) == 0) face.imagePath else null
    }
    @Transaction open suspend fun save(face: FaceEntity, entry: EntryEntity, isNew: Boolean, profileId: String) {
        putFace(face); putEntry(entry)
        if (isNew) putMembership(ProfileEntry(profileId, entry.id, nextPosition(profileId)))
    }
    @Transaction open suspend fun saveExisting(face: FaceEntity, entry: EntryEntity, expectedFace: FaceEntity, expectedEntry: EntryEntity): String? {
        val currentEntry = entryById(entry.id) ?: throw IllegalStateException("Card was deleted; reopen the wallet")
        val currentFace = faceForEntry(entry.id) ?: throw IllegalStateException("Card face is missing; reopen the wallet")
        require(currentEntry.toModel() == expectedEntry.toModel() && currentFace == expectedFace) { "Card changed; reopen before saving" }
        putFace(face)
        putEntry(entry)
        return currentFace.imagePath.takeIf { it != face.imagePath }
    }
    @Query("SELECT entryId FROM profile_entries WHERE profileId = :profileId AND visible = 1 ORDER BY position, entryId") abstract suspend fun orderedIds(profileId: String): List<String>
    @Transaction open suspend fun moveToEdge(profileId: String, id: String, first: Boolean) {
        val ids = orderedIds(profileId)
        val index = ids.indexOf(id)
        if (index < 0) return
        val delta = if (first) -index else ids.lastIndex - index
        reorder(profileId, moveCard(ids, id, delta))
    }
    @Transaction open suspend fun reorder(profileId: String, ids: List<String>) {
        ids.forEachIndexed { index, id -> updatePosition(profileId, id, index) }
    }
    @Query("UPDATE profile_entries SET position = :position WHERE profileId = :profileId AND entryId = :id") abstract suspend fun updatePosition(profileId: String, id: String, position: Int)
}
internal const val WALLET_SCHEMA_VERSION = 23
@ConstructedBy(WalletDatabaseConstructor::class)
@Database(
    entities = [
        FaceEntity::class,
        EntryEntity::class,
        ProfileEntity::class,
        ProfileEntry::class,
        FinancialAccountEntity::class,
        AccountBindingEntity::class,
        BalanceSnapshotEntity::class,
        TransactionEntity::class,
        RemoteConnectionEntity::class,
        RemoteAccountEntity::class,
        RemoteBindingEntity::class,
        RemoteSelectionEntity::class,
        AccountTotalExclusionEntity::class,
        RemoteTotalExclusionEntity::class
    ],
    version = WALLET_SCHEMA_VERSION,
    exportSchema = true
)
abstract class WalletDatabase : RoomDatabase() {
    abstract fun walletDao(): WalletDao
    abstract fun financeDao(): FinanceDao
    abstract fun remoteDao(): RemoteDao
    companion object {
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE profile_entries ADD COLUMN displayCurrency TEXT")
                db.execSQL("CREATE TABLE account_bindings_new (`profileId` TEXT NOT NULL, `entryId` TEXT NOT NULL, `accountId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `entryId`, `accountId`), FOREIGN KEY(`profileId`, `entryId`) REFERENCES `profile_entries`(`profileId`, `entryId`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`profileId`, `accountId`) REFERENCES `financial_accounts`(`profileId`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("INSERT INTO account_bindings_new(profileId, entryId, accountId, createdAt) SELECT profileId, entryId, accountId, createdAt FROM account_bindings")
                db.execSQL("DROP TABLE account_bindings")
                db.execSQL("ALTER TABLE account_bindings_new RENAME TO account_bindings")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_account_bindings_profileId_accountId ON account_bindings(profileId, accountId)")
                db.execSQL("CREATE TABLE remote_bindings_new (`profileId` TEXT NOT NULL, `entryId` TEXT NOT NULL, `connectionId` TEXT NOT NULL, `accountId` TEXT NOT NULL, PRIMARY KEY(`profileId`, `entryId`, `connectionId`, `accountId`), FOREIGN KEY(`profileId`, `entryId`) REFERENCES `profile_entries`(`profileId`, `entryId`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`profileId`, `connectionId`) REFERENCES `remote_connections`(`profileId`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("INSERT INTO remote_bindings_new(profileId, entryId, connectionId, accountId) SELECT profileId, entryId, connectionId, accountId FROM remote_bindings")
                db.execSQL("DROP TABLE remote_bindings")
                db.execSQL("ALTER TABLE remote_bindings_new RENAME TO remote_bindings")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_remote_bindings_connectionId ON remote_bindings(connectionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_remote_bindings_profileId_connectionId ON remote_bindings(profileId, connectionId)")
            }
        }
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE faces ADD COLUMN showAccountName INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE faces ADD COLUMN showAmount INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE faces ADD COLUMN accountNameX REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE faces ADD COLUMN accountNameY REAL NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE faces ADD COLUMN amountX REAL NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE faces ADD COLUMN amountY REAL NOT NULL DEFAULT 1")
            }
        }
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE remote_connections ADD COLUMN authMode TEXT NOT NULL DEFAULT 'MCP'")
                db.execSQL("ALTER TABLE remote_connections ADD COLUMN displayName TEXT")
            }
        }
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE remote_connections ADD COLUMN originalCount INTEGER")
                db.execSQL("DROP INDEX IF EXISTS index_remote_connections_profileId")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_remote_connections_profileId ON remote_connections (profileId)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_remote_connections_profileId_id ON remote_connections (profileId, id)")
                db.execSQL("CREATE TABLE IF NOT EXISTS remote_selection (profileId TEXT NOT NULL, connectionId TEXT NOT NULL, generation INTEGER NOT NULL, PRIMARY KEY(profileId), FOREIGN KEY(profileId) REFERENCES profiles(id) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(profileId, connectionId) REFERENCES remote_connections(profileId, id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_remote_selection_connectionId ON remote_selection (connectionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_remote_selection_profileId_connectionId ON remote_selection (profileId, connectionId)")
                db.execSQL("INSERT INTO remote_selection(profileId, connectionId, generation) SELECT profileId, id, 0 FROM remote_connections")
                db.execSQL("CREATE TABLE remote_bindings_new (profileId TEXT NOT NULL, entryId TEXT NOT NULL, connectionId TEXT NOT NULL, accountId TEXT NOT NULL, PRIMARY KEY(profileId, entryId, connectionId), FOREIGN KEY(profileId, entryId) REFERENCES profile_entries(profileId, entryId) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(profileId, connectionId) REFERENCES remote_connections(profileId, id) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("INSERT INTO remote_bindings_new(profileId, entryId, connectionId, accountId) SELECT profileId, entryId, connectionId, accountId FROM remote_bindings")
                db.execSQL("DROP TABLE remote_bindings")
                db.execSQL("ALTER TABLE remote_bindings_new RENAME TO remote_bindings")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_remote_bindings_connectionId ON remote_bindings (connectionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_remote_bindings_profileId_connectionId ON remote_bindings (profileId, connectionId)")
            }
        }
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE remote_connections ADD COLUMN lastFailure TEXT")
            }
        }
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE remote_accounts ADD COLUMN cachedAt INTEGER")
                db.execSQL("ALTER TABLE remote_accounts ADD COLUMN stale INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE remote_accounts SET cachedAt = (SELECT syncedAt FROM remote_connections WHERE id = remote_accounts.connectionId)")
            }
        }
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `remote_connections` (`id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `url` TEXT NOT NULL, `remoteProfileId` TEXT NOT NULL, `skipTls` INTEGER NOT NULL, `syncedAt` INTEGER, `truncated` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_remote_connections_profileId` ON `remote_connections` (`profileId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `remote_accounts` (`connectionId` TEXT NOT NULL, `accountId` TEXT NOT NULL, `name` TEXT NOT NULL, `currency` TEXT NOT NULL, `type` TEXT NOT NULL, `value` TEXT, `valueType` TEXT, `updatedAt` TEXT, PRIMARY KEY(`connectionId`, `accountId`), FOREIGN KEY(`connectionId`) REFERENCES `remote_connections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `remote_bindings` (`profileId` TEXT NOT NULL, `entryId` TEXT NOT NULL, `connectionId` TEXT NOT NULL, `accountId` TEXT NOT NULL, PRIMARY KEY(`profileId`, `entryId`), FOREIGN KEY(`profileId`, `entryId`) REFERENCES `profile_entries`(`profileId`, `entryId`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`connectionId`) REFERENCES `remote_connections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_remote_bindings_connectionId` ON `remote_bindings` (`connectionId`)")
            }
        }
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE faces ADD COLUMN zoom REAL NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE faces ADD COLUMN offsetX REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE faces ADD COLUMN offsetY REAL NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE profile_entries ADD COLUMN showBalance INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE financial_accounts ADD COLUMN note TEXT NOT NULL DEFAULT ''")
            }
        }
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `profiles` ADD COLUMN `sourceType` TEXT NOT NULL DEFAULT 'MANUAL'")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `financial_accounts` (`id` TEXT NOT NULL, " +
                        "`profileId` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, `currencyCode` TEXT NOT NULL, `sourceType` TEXT NOT NULL, " +
                        "`archived` INTEGER NOT NULL DEFAULT 0, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                        "FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_financial_accounts_profileId_id` " +
                        "ON `financial_accounts` (`profileId`, `id`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `account_bindings` (`profileId` TEXT NOT NULL, " +
                        "`entryId` TEXT NOT NULL, `accountId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `entryId`), " +
                        "FOREIGN KEY(`profileId`, `entryId`) REFERENCES `profile_entries`(`profileId`, `entryId`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                        "FOREIGN KEY(`profileId`, `accountId`) REFERENCES `financial_accounts`(`profileId`, `id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_account_bindings_profileId_accountId` " +
                        "ON `account_bindings` (`profileId`, `accountId`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `balance_snapshots` (`id` TEXT NOT NULL, " +
                        "`accountId` TEXT NOT NULL, `occurredAt` INTEGER NOT NULL, `recordedAt` INTEGER NOT NULL, " +
                        "`signedAmountMinor` INTEGER NOT NULL, `currencyCode` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL DEFAULT '', `note` TEXT NOT NULL DEFAULT '', " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, " +
                        "PRIMARY KEY(`id`), FOREIGN KEY(`accountId`) REFERENCES `financial_accounts`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_balance_snapshots_accountId_occurredAt_recordedAt` " +
                        "ON `balance_snapshots` (`accountId`, `occurredAt`, `recordedAt`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `transactions` (`id` TEXT NOT NULL, " +
                        "`accountId` TEXT NOT NULL, `occurredAt` INTEGER NOT NULL, `recordedAt` INTEGER NOT NULL, " +
                        "`signedAmountMinor` INTEGER NOT NULL, `currencyCode` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, `category` TEXT NOT NULL DEFAULT '', " +
                        "`description` TEXT NOT NULL DEFAULT '', `externalId` TEXT, `transferGroupId` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, " +
                        "PRIMARY KEY(`id`), FOREIGN KEY(`accountId`) REFERENCES `financial_accounts`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_transactions_accountId_occurredAt_recordedAt` " +
                        "ON `transactions` (`accountId`, `occurredAt`, `recordedAt`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_transactions_accountId_externalId` " +
                        "ON `transactions` (`accountId`, `externalId`)"
                )
            }
        }
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE entries ADD COLUMN cardKind TEXT NOT NULL DEFAULT 'PAYMENT'")
                db.execSQL("ALTER TABLE entries ADD COLUMN network TEXT")
                db.execSQL("UPDATE entries SET cardKind = 'ACCOUNT' WHERE category = 'Account'")
            }
        }
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE faces ADD COLUMN overlayTextScale REAL NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE faces ADD COLUMN overlayTextColor INTEGER")
            }
        }
        // Move only untouched legacy defaults: account name top-left, amount bottom-left.
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    "UPDATE faces SET accountNameY = 0, amountX = 0 " +
                        "WHERE accountNameX = 0 AND accountNameY = 1 AND amountX = 1 AND amountY = 1"
                )
            }
        }
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE faces ADD COLUMN accountNameScale REAL NOT NULL DEFAULT 1")
                db.execSQL("UPDATE faces SET accountNameScale = overlayTextScale")
            }
        }
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE entries ADD COLUMN tier TEXT")
            }
        }
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE entries ADD COLUMN tiers TEXT")
            }
        }
        // Free-text categories collapse to the fixed card types; provider starts empty.
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE entries ADD COLUMN provider TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE entries SET category = CASE " +
                        "WHEN category IN ('借记卡','银行储蓄','储蓄卡','Debit','DEBIT') THEN '借记卡' " +
                        "WHEN category IN ('信用卡','Credit','CREDIT') THEN '信用卡' " +
                        "WHEN category IN ('预付卡','钱包','交通卡','Prepaid','PREPAID') THEN '预付卡' " +
                        "ELSE '' END"
                )
            }
        }
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE profile_entries ADD COLUMN supportedCurrencies TEXT")
            }
        }
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE profile_entries ADD COLUMN includeInTotal INTEGER NOT NULL DEFAULT 1")
            }
        }
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE profile_entries ADD COLUMN spendCurrencyAuto INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `account_total_exclusions` (`profileId` TEXT NOT NULL, `accountId` TEXT NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `accountId`), FOREIGN KEY(`profileId`, `accountId`) REFERENCES `financial_accounts`(`profileId`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `remote_total_exclusions` (`profileId` TEXT NOT NULL, `connectionId` TEXT NOT NULL, `accountId` TEXT NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `connectionId`, `accountId`), FOREIGN KEY(`profileId`, `connectionId`) REFERENCES `remote_connections`(`profileId`, `id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `account_total_exclusions`(`profileId`, `accountId`) " +
                        "SELECT b.profileId, b.accountId FROM account_bindings b " +
                        "JOIN profile_entries pe ON pe.profileId = b.profileId AND pe.entryId = b.entryId " +
                        "GROUP BY b.profileId, b.accountId HAVING MAX(pe.includeInTotal) = 0"
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `remote_total_exclusions`(`profileId`, `connectionId`, `accountId`) " +
                        "SELECT b.profileId, b.connectionId, b.accountId FROM remote_bindings b " +
                        "JOIN profile_entries pe ON pe.profileId = b.profileId AND pe.entryId = b.entryId " +
                        "GROUP BY b.profileId, b.connectionId, b.accountId HAVING MAX(pe.includeInTotal) = 0"
                )
            }
        }
        val MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
            MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
            MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15,
            MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21,
            MIGRATION_21_22, MIGRATION_22_23
        )
    }
}

@Suppress("KotlinNoActualForExpect")
expect object WalletDatabaseConstructor : RoomDatabaseConstructor<WalletDatabase> {
    override fun initialize(): WalletDatabase
}

class WalletRepository(
    private val platform: PlatformServices,
    private val dao: WalletDao,
    val profileId: String = "default",
) {
    val profile = dao.profile(profileId).map { it?.toModel() }
    val cards = dao.cards(profileId).map { rows -> rows.map { it.toDisplayCard() } }
    suspend fun layout(value: String) = dao.setLayout(profileId, value)
    suspend fun reorder(ids: List<String>) = dao.reorder(profileId, ids)
    suspend fun delete(id: String) = dao.removeFromProfile(profileId, id)
    suspend fun permanentlyDelete(id: String) = DataSafetyCoordinator.locked {
        val path = dao.permanentlyRemove(id)
        if (path != null) withContext(Dispatchers.Default) {
            FaceThumbnails.delete(platform, path)
            runCatching { FileSystem.SYSTEM.delete(path.toPath()) }
        }
    }
    suspend fun save(
        existing: DisplayCard?,
        name: String,
        description: String,
        provider: String,
        category: String,
        image: String?,
        fit: String,
        ratio: Float,
        corner: Int,
        zoom: Float = 1f,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        overlay: CardOverlaySettings = existing?.face?.overlay ?: CardOverlaySettings(),
        cardKind: CardKind? = null,
        network: String? = null,
        networkTiers: Map<String, String> = emptyMap(),
        supportedCurrencies: Set<String>? = existing?.supportedCurrencies,
        spendCurrencyAuto: Boolean = existing?.spendCurrencyAuto ?: supportedCurrencies.isNullOrEmpty(),
        displayCurrency: String? = existing?.displayCurrency,
        removeImage: Boolean = false,
    ) = DataSafetyCoordinator.locked {
        require(overlay.isValid()) { AppLocale.text(CardfolioResources.string.error_overlay_position) }
        val resolvedProvider = provider.trim().take(120)
        require(resolvedProvider.none(Char::isISOControl)) { AppLocale.text(CardfolioResources.string.error_provider_name) }
        val resolvedSupported = (supportedCurrencies ?: emptySet())
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        require(resolvedSupported.size <= 20) { AppLocale.text(CardfolioResources.string.error_spend_currency_limit) }
        resolvedSupported.forEach { require(isCurrencyCode(it)) { AppLocale.text(CardfolioResources.string.error_spend_currency_code) } }
        val resolvedDisplay = displayCurrency?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: existing?.displayCurrency?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: defaultCurrencyCode()
        require(isCurrencyCode(resolvedDisplay)) { AppLocale.text(CardfolioResources.string.error_display_currency) }
        val path = when {
            removeImage -> ""
            image != null -> importImage(image)
            else -> existing?.face?.imagePath.orEmpty()
        }
        val face = CardFace(existing?.face?.id ?: uuid4().toString(), path, fit, ratio, corner, zoom, offsetX, offsetY, overlay)
        val kind = cardKind ?: existing?.entry?.cardKind ?: CardKind.PAYMENT
        val resolvedNetwork = if (!kind.acceptsNetwork) null else if (cardKind != null) {
            network?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
        } else existing?.entry?.network
        require(resolvedNetwork == null || resolvedNetwork.none(Char::isISOControl)) { AppLocale.text(CardfolioResources.string.error_network_name) }
        val resolvedTiers = when {
            CardRole.PAYMENT !in kind.roles || resolvedNetwork == null -> emptyMap()
            cardKind != null -> sanitizeNetworkTiers(networkTiers, networkTokens(resolvedNetwork))
            else -> existing?.entry?.networkTiers.orEmpty()
        }
        val entry = WalletEntry(
            existing?.entry?.id ?: uuid4().toString(),
            face.id,
            name,
            description,
            normalizeCardCategory(category),
            kind,
            resolvedNetwork,
            resolvedTiers,
            resolvedProvider,
        )
        val previous = if (existing == null) {
            dao.save(face.toEntity(), entry.toEntity(), true, profileId)
            null
        } else try {
            dao.saveExisting(face.toEntity(), entry.toEntity(), existing.face.toEntity(), existing.entry.toEntity())
        } catch (error: IllegalStateException) {
            throw IllegalStateException(AppLocale.text(CardfolioResources.string.error_card_changed), error)
        }
        dao.setSupportedCurrencies(
            profileId,
            entry.id,
            encodeCurrencyCodes(resolvedSupported),
            spendCurrencyAuto || resolvedSupported.isEmpty(),
        )
        dao.setDisplayCurrency(profileId, entry.id, resolvedDisplay)
        if (!previous.isNullOrBlank() && dao.imageReferences(previous) == 0) withContext(Dispatchers.Default) {
            FaceThumbnails.delete(platform, previous)
            runCatching { FileSystem.SYSTEM.delete(previous.toPath()) }
        }
    }

    private suspend fun importImage(uri: String): String = withContext(Dispatchers.Default) {
        val directory = platform.filesDir.toPath() / "card-faces"
        FileSystem.SYSTEM.createDirectories(directory)
        val source = directory / "face-${uuid4()}.source"
        try {
            val input = platform.openInput(uri)
                ?: throw IllegalArgumentException(AppLocale.text(CardfolioResources.string.error_image_open))
            input.closeAfter { stream ->
                FileSystem.SYSTEM.sink(source).buffer().closeAfter { stream.readAll(it) }
            }
            require((FileSystem.SYSTEM.metadataOrNull(source)?.size ?: 0L) > 0L) {
                AppLocale.text(CardfolioResources.string.error_image_empty)
            }
            val stored = directory / "face-${uuid4()}.webp"
            if (FaceImages.writeWebp(platform, source, stored, FaceImages.STORED_MAX_SIDE, FaceImages.STORED_QUALITY)) {
                runCatching { FileSystem.SYSTEM.delete(source) }
                FaceThumbnails.ensure(platform, stored.toString())
                stored.toString()
            } else {
                // Keep the picked bytes when this device cannot decode the format; the
                // picker already accepted it and Coil may still display it.
                runCatching { FileSystem.SYSTEM.delete(stored) }
                source.toString()
            }
        } catch (error: Exception) {
            runCatching { FileSystem.SYSTEM.delete(source) }
            throw error
        }
    }
}
