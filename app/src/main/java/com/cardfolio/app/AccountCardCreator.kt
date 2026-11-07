package com.cardfolio.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.withTransaction
import com.cardfolio.app.finance.data.RoomAccountBindingRepository
import com.cardfolio.app.finance.data.RoomBalanceEventRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Creates only the display entry and binding; the financial account remains independent. */
class AccountCardCreator(private val context: Context, private val db: WalletDatabase) {
    suspend fun create(profileId: String, accountId: String, name: String): String = DataSafetyCoordinator.locked {
        createWhileLocked(profileId, accountId, name)
    }

    // The caller must already hold DataSafetyCoordinator; the mutex is not reentrant.
    internal suspend fun createWhileLocked(profileId: String, accountId: String, name: String): String {
        val entryId = UUID.randomUUID().toString()
        val faceId = UUID.randomUUID().toString()
        val image = withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "card-faces").apply { mkdirs() }
            val file = File.createTempFile("face-", ".image", dir)
            try {
                val bitmap = Bitmap.createBitmap(960, 605, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.rgb(36, 48, 83))
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 52f }
                    canvas.drawText(name.take(24), 56f, 115f, paint)
                    paint.textSize = 25f
                    canvas.drawText("ACCOUNT", 56f, 530f, paint)
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                } finally { bitmap.recycle() }
                file
            } catch (e: Exception) { file.delete(); throw e }
        }
        db.withTransaction {
            val dao = db.financeDao()
            val bindings = RoomAccountBindingRepository(db, dao, RoomBalanceEventRepository(db, dao))
            db.walletDao().save(CardFace(faceId, image.absolutePath).toEntity(), WalletEntry(entryId, faceId, name, "", "Account").toEntity(), true, profileId)
            bindings.bind(profileId, entryId, accountId)
        }
        return entryId
    }
}
