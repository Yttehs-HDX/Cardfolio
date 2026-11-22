package com.shettydev.cardfolio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.withTransaction
import com.shettydev.cardfolio.finance.AccountIdentity
import com.shettydev.cardfolio.finance.data.RoomAccountBindingRepository
import com.shettydev.cardfolio.finance.data.RoomBalanceEventRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** Creates only the display entry and binding; the financial account remains independent. */
class AccountCardCreator(private val context: Context, private val db: WalletDatabase) {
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
        val entryId = UUID.randomUUID().toString()
        val faceId = UUID.randomUUID().toString()
        val image = withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "card-faces").apply { mkdirs() }
            val file = File.createTempFile("face-", ".image", dir)
            try {
                val bitmap = renderCard(name)
                try {
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally {
                    bitmap.recycle()
                }
                file
            } catch (e: Exception) { file.delete(); throw e }
        }
        try {
            db.withTransaction {
                val dao = db.financeDao()
                val bindings = RoomAccountBindingRepository(db, dao, RoomBalanceEventRepository(db, dao))
                db.walletDao().save(CardFace(faceId, image.absolutePath).toEntity(), WalletEntry(entryId, faceId, name, "", "", CardKind.ACCOUNT).toEntity(), true, profileId)
                bindings.bind(profileId, entryId, accountId, confirmedConflicts)
            }
        } catch (e: Throwable) {
            image.delete()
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
                val oldImage = File(face.imagePath)
                if (!oldImage.isFile) return@forEach
                val expected = renderCard(oldName)
                try {
                    if (!matchesTemplate(oldImage, expected)) return@forEach
                    val directory = oldImage.parentFile ?: File(context.filesDir, "card-faces").apply { mkdirs() }
                    val replacement = writeImage(directory, newName)
                    try {
                        db.withTransaction {
                            db.walletDao().putFace(face.copy(imagePath = replacement.absolutePath))
                            if (entry.name == oldName) db.walletDao().putEntry(entry.copy(name = newName))
                        }
                    } catch (failure: Exception) {
                        replacement.delete()
                        throw failure
                    }
                    if (db.walletDao().imageReferences(face.imagePath) == 0) {
                        FaceThumbnails.delete(context, face.imagePath)
                        oldImage.delete()
                    }
                    updated++
                } finally {
                    expected.recycle()
                }
            }
            updated
        }

    private suspend fun matchesTemplate(file: File, expected: Bitmap): Boolean = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth != expected.width || bounds.outHeight != expected.height) return@withContext false
        val current = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext false
        try {
            current.sameAs(expected)
        } finally {
            current.recycle()
        }
    }

    private suspend fun writeImage(directory: File, name: String): File = withContext(Dispatchers.IO) {
        val replacement = File.createTempFile("face-", ".image", directory)
        try {
            val bitmap = renderCard(name)
            try {
                FileOutputStream(replacement).use { output ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                    output.fd.sync()
                }
            } finally {
                bitmap.recycle()
            }
            replacement
        } catch (e: Exception) {
            replacement.delete()
            throw e
        }
    }

    private fun renderCard(name: String): Bitmap {
        val bitmap = Bitmap.createBitmap(960, 605, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(36, 48, 83))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 52f }
            canvas.drawText(name.take(24), 56f, 115f, paint)
            paint.textSize = 25f
            canvas.drawText("ACCOUNT", 56f, 530f, paint)
            return bitmap
        } catch (e: Exception) {
            bitmap.recycle()
            throw e
        }
    }
}
