package com.shettydev.cardfolio.finance.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.shettydev.cardfolio.ProfileEntity
import com.shettydev.cardfolio.ProfileEntry

@Entity(
    tableName = "financial_accounts",
    foreignKeys = [
        ForeignKey(
            entity = ProfileEntity::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["profileId", "id"], unique = true)]
)
data class FinancialAccountEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val name: String,
    val category: String,
    val kind: String,
    val currencyCode: String,
    val sourceType: String,
    @ColumnInfo(defaultValue = "0") val archived: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "''") val note: String = ""
)

@Entity(
    tableName = "account_bindings",
    primaryKeys = ["profileId", "entryId", "accountId"],
    foreignKeys = [
        ForeignKey(
            entity = ProfileEntry::class,
            parentColumns = ["profileId", "entryId"],
            childColumns = ["profileId", "entryId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = FinancialAccountEntity::class,
            parentColumns = ["profileId", "id"],
            childColumns = ["profileId", "accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["profileId", "accountId"])]
)
data class AccountBindingEntity(
    val profileId: String,
    val entryId: String,
    val accountId: String,
    val createdAt: Long
)

@Entity(
    tableName = "balance_snapshots",
    foreignKeys = [
        ForeignKey(
            entity = FinancialAccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["accountId", "occurredAt", "recordedAt"])]
)
data class BalanceSnapshotEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val occurredAt: Long,
    val recordedAt: Long,
    val signedAmountMinor: Long,
    val currencyCode: String,
    @ColumnInfo(defaultValue = "''") val description: String,
    @ColumnInfo(defaultValue = "''") val note: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = FinancialAccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["accountId", "occurredAt", "recordedAt"]),
        Index(value = ["accountId", "externalId"], unique = true)
    ]
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val occurredAt: Long,
    val recordedAt: Long,
    val signedAmountMinor: Long,
    val currencyCode: String,
    val kind: String,
    @ColumnInfo(defaultValue = "''") val category: String,
    @ColumnInfo(defaultValue = "''") val description: String,
    val externalId: String?,
    val transferGroupId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?
)
