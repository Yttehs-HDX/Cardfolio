package com.shettydev.cardfolio

import com.benasher44.uuid.uuid4
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.data.RoomAccountBindingRepository
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import com.shettydev.cardfolio.withTransaction
import kotlin.math.max
import okio.Path.Companion.toPath

/** Creates only the display entry and binding; the financial account remains independent. */
class AccountCardCreator(
    private val db: WalletDatabase,
    private val platform: PlatformServices,
) {
    suspend fun create(
        profileId: String,
        accountId: String,
        name: String,
        confirmedConflicts: Set<AccountIdentity> = emptySet(),
    ): String = DataSafetyCoordinator.locked {
        createWhileLocked(profileId, accountId, name, confirmedConflicts)
    }

    // The caller must already hold DataSafetyCoordinator; the mutex is not reentrant.
    internal suspend fun createWhileLocked(
        profileId: String,
        accountId: String,
        name: String,
        confirmedConflicts: Set<AccountIdentity> = emptySet(),
    ): String {
        val entryId = uuid4().toString()
        val faceId = uuid4().toString()
        val image = withContext(Dispatchers.Default) {
            writeImage(platform.filesDir.toPath() / "card-faces", name)
        }
        try {
            db.withTransaction {
                val dao = db.financeDao()
                val bindings = RoomAccountBindingRepository(db, dao, RoomBalanceEventRepository(db, dao))
                db.walletDao().save(CardFace(faceId, image.toString()).toEntity(), WalletEntry(entryId, faceId, name, "", "", CardKind.ACCOUNT).toEntity(), true, profileId)
                bindings.bind(profileId, entryId, accountId, confirmedConflicts)
            }
        } catch (e: Throwable) {
            runCatching { FileSystem.SYSTEM.delete(image) }
            throw e
        }
        return entryId
    }

    /**
     * Repoints generated account cards after an account rename. A card is only touched when its
     * image still matches the old template pixel-for-pixel, so custom artwork is never overwritten.
     * The replacement gets a new file path so Coil cannot serve the old bitmap from its cache.
     * Returns the number of refreshed cards.
     */
    suspend fun refreshName(profileId: String, accountId: String, oldName: String, newName: String): Int =
        DataSafetyCoordinator.locked {
            var updated = 0
            db.financeDao().bindingsForAccount(profileId, accountId).forEach { entryId ->
                val entry = db.walletDao().entryById(entryId) ?: return@forEach
                if (entry.cardKind != CardKind.ACCOUNT.name) return@forEach
                val face = db.walletDao().faceForEntry(entryId) ?: return@forEach
                val oldImage = face.imagePath.toPath()
                if (FileSystem.SYSTEM.metadataOrNull(oldImage)?.isRegularFile != true) return@forEach
                val expected = renderCard(oldName)
                if (!matchesTemplate(oldImage, expected)) return@forEach
                val directory = oldImage.parent ?: (platform.filesDir.toPath() / "card-faces")
                val replacement = writeImage(directory, newName)
                try {
                    db.withTransaction {
                        db.walletDao().putFace(face.copy(imagePath = replacement.toString()))
                        if (entry.name == oldName) db.walletDao().putEntry(entry.copy(name = newName))
                    }
                } catch (failure: Exception) {
                    runCatching { FileSystem.SYSTEM.delete(replacement) }
                    throw failure
                }
                if (db.walletDao().imageReferences(face.imagePath) == 0) {
                    FaceThumbnails.delete(platform, face.imagePath)
                    runCatching { FileSystem.SYSTEM.delete(oldImage) }
                }
                updated++
            }
            updated
        }

    private suspend fun matchesTemplate(file: Path, expected: DecodedImage): Boolean = withContext(Dispatchers.Default) {
        val current = platform.decodeImage(file.toString(), max(expected.width, expected.height))
            ?: return@withContext false
        current.width == expected.width &&
            current.height == expected.height &&
            current.argb.contentEquals(expected.argb)
    }

    private suspend fun writeImage(directory: Path, name: String): Path = withContext(Dispatchers.Default) {
        val replacement = directory / "face-${uuid4()}.png"
        try {
            check(writeEncodedImage(platform, renderCard(name), replacement, 100, ".png"))
            replacement
        } catch (e: Exception) {
            runCatching { FileSystem.SYSTEM.delete(replacement) }
            throw e
        }
    }

    private fun renderCard(name: String): DecodedImage =
        requireNotNull(platform.renderAccountCard(name.take(24), 960, 605))
}
