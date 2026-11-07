package com.cardfolio.app

import android.content.Context
import android.net.Uri
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Entity(tableName = "faces")
data class FaceEntity(@PrimaryKey val id: String, val imagePath: String, val fit: String, val ratio: Float, val corner: Int, @ColumnInfo(defaultValue = "1") val zoom: Float = 1f, @ColumnInfo(defaultValue = "0") val offsetX: Float = 0f, @ColumnInfo(defaultValue = "0") val offsetY: Float = 0f)
@Entity(tableName = "entries", foreignKeys = [ForeignKey(entity = FaceEntity::class, parentColumns = ["id"], childColumns = ["faceId"], onDelete = ForeignKey.RESTRICT)], indices = [Index("faceId")])
data class EntryEntity(@PrimaryKey val id: String, val faceId: String, val name: String, val description: String, val category: String)
@Entity(tableName = "profiles")
data class ProfileEntity(@PrimaryKey val id: String, val name: String, val layout: String)
@Entity(tableName = "profile_entries", primaryKeys = ["profileId", "entryId"], foreignKeys = [ForeignKey(entity = ProfileEntity::class, parentColumns = ["id"], childColumns = ["profileId"], onDelete = ForeignKey.CASCADE), ForeignKey(entity = EntryEntity::class, parentColumns = ["id"], childColumns = ["entryId"], onDelete = ForeignKey.CASCADE)], indices = [Index("entryId")])
data class ProfileEntry(val profileId: String, val entryId: String, val position: Int, val visible: Boolean = true)
data class DisplayCardRow(@Embedded val entry: EntryEntity, @Embedded(prefix = "face_") val face: FaceEntity)
internal fun CardFace.toEntity() = FaceEntity(id, imagePath, fit, ratio, corner, zoom, offsetX, offsetY)
internal fun WalletEntry.toEntity() = EntryEntity(id, faceId, name, description, category)
internal fun Profile.toEntity() = ProfileEntity(id, name, layout)
private fun FaceEntity.toModel() = CardFace(id, imagePath, fit, ratio, corner, zoom, offsetX, offsetY)
private fun EntryEntity.toModel() = WalletEntry(id, faceId, name, description, category)
private fun ProfileEntity.toModel() = Profile(id, name, layout)

@Dao
abstract class WalletDao {
    @Query("SELECT * FROM profiles WHERE id = :id") abstract fun profile(id: String): Flow<ProfileEntity?>
    @Query("SELECT entries.*, faces.id AS face_id, faces.imagePath AS face_imagePath, faces.fit AS face_fit, faces.ratio AS face_ratio, faces.corner AS face_corner, faces.zoom AS face_zoom, faces.offsetX AS face_offsetX, faces.offsetY AS face_offsetY FROM profile_entries JOIN entries ON entries.id = profile_entries.entryId JOIN faces ON faces.id = entries.faceId WHERE profile_entries.profileId = :profileId AND profile_entries.visible = 1 ORDER BY profile_entries.position, entries.id") abstract fun cards(profileId: String): Flow<List<DisplayCardRow>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertProfile(profile: ProfileEntity)
    @Upsert abstract suspend fun putFace(face: FaceEntity)
    @Upsert abstract suspend fun putEntry(entry: EntryEntity)
    @Upsert abstract suspend fun putMembership(item: ProfileEntry)
    @Query("UPDATE profiles SET layout = :layout WHERE id = :profileId") abstract suspend fun setLayout(profileId: String, layout: String)
    @Query("UPDATE profiles SET name = :name WHERE id = :profileId") abstract suspend fun renameProfile(profileId: String, name: String)
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM profile_entries WHERE profileId = :profileId") abstract suspend fun nextPosition(profileId: String): Int
    @Query("DELETE FROM entries WHERE id = :id") abstract suspend fun deleteEntry(id: String)
    @Query("SELECT faces.* FROM faces JOIN entries ON faces.id = entries.faceId WHERE entries.id = :id") abstract suspend fun faceForEntry(id: String): FaceEntity?
    @Query("DELETE FROM faces WHERE id = :id AND NOT EXISTS (SELECT 1 FROM entries WHERE faceId = :id)") abstract suspend fun deleteUnusedFace(id: String): Int
    @Query("SELECT COUNT(*) FROM faces WHERE imagePath = :path") abstract suspend fun imageReferences(path: String): Int
    @Transaction open suspend fun remove(id: String): String? {
        val face = faceForEntry(id) ?: return null
        deleteEntry(id)
        return if (deleteUnusedFace(face.id) == 1 && imageReferences(face.imagePath) == 0) face.imagePath else null
    }
    @Transaction open suspend fun save(face: FaceEntity, entry: EntryEntity, isNew: Boolean, profileId: String) {
        putFace(face); putEntry(entry)
        if (isNew) putMembership(ProfileEntry(profileId, entry.id, nextPosition(profileId)))
    }
    @Query("SELECT entryId FROM profile_entries WHERE profileId = :profileId AND visible = 1 ORDER BY position, entryId") abstract suspend fun orderedIds(profileId: String): List<String>
    @Transaction open suspend fun move(profileId: String, id: String, delta: Int) {
        reorder(profileId, moveCard(orderedIds(profileId), id, delta))
    }
    @Transaction open suspend fun reorder(profileId: String, ids: List<String>) {
        ids.forEachIndexed { index, id -> updatePosition(profileId, id, index) }
    }
    @Query("UPDATE profile_entries SET position = :position WHERE profileId = :profileId AND entryId = :id") abstract suspend fun updatePosition(profileId: String, id: String, position: Int)
}
@Database(entities = [FaceEntity::class, EntryEntity::class, ProfileEntity::class, ProfileEntry::class], version = 2, exportSchema = false)
abstract class WalletDatabase : RoomDatabase() {
    abstract fun walletDao(): WalletDao
    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE faces ADD COLUMN zoom REAL NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE faces ADD COLUMN offsetX REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE faces ADD COLUMN offsetY REAL NOT NULL DEFAULT 0")
            }
        }
    }
}

class WalletRepository(private val context: Context, private val dao: WalletDao) {
    val profileId = "default"
    val profile = dao.profile(profileId).map { it?.toModel() }
    val cards = dao.cards(profileId).map { rows -> rows.map { DisplayCard(it.entry.toModel(), it.face.toModel()) } }
    suspend fun initialize() = dao.insertProfile(Profile(profileId, "我的卡包").toEntity())
    suspend fun layout(value: String) = dao.setLayout(profileId, value)
    suspend fun rename(value: String) = dao.renameProfile(profileId, value)
    suspend fun move(id: String, delta: Int) = dao.move(profileId, id, delta)
    suspend fun reorder(ids: List<String>) = dao.reorder(profileId, ids)
    suspend fun delete(id: String) {
        val path = dao.remove(id)
        if (path != null) withContext(Dispatchers.IO) { File(path).delete() }
    }
    suspend fun save(existing: DisplayCard?, name: String, description: String, category: String, image: Uri?, fit: String, ratio: Float, corner: Int, zoom: Float = 1f, offsetX: Float = 0f, offsetY: Float = 0f) {
        val path = if (image != null) importImage(image) else requireNotNull(existing).face.imagePath
        val face = CardFace(existing?.face?.id ?: UUID.randomUUID().toString(), path, fit, ratio, corner, zoom, offsetX, offsetY)
        val entry = WalletEntry(existing?.entry?.id ?: UUID.randomUUID().toString(), face.id, name, description, category)
        try { dao.save(face.toEntity(), entry.toEntity(), existing == null, profileId) } catch (e: Exception) {
            if (image != null) File(path).delete()
            throw e
        }
        val previous = existing?.face?.imagePath
        if (image != null && previous != null && dao.imageReferences(previous) == 0) withContext(Dispatchers.IO) { File(previous).delete() }
    }
    private suspend fun importImage(uri: Uri): String = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "card-faces").apply { mkdirs() }
        val target = File(dir, UUID.randomUUID().toString())
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法打开图片" }
                target.outputStream().use { input.copyTo(it) }
            }
            require(target.length() > 0) { "图片为空" }
            target.absolutePath
        } catch (e: Exception) { target.delete(); throw e }
    }
}
