package com.shettydev.cardfolio
import kotlinx.cinterop.*
import platform.Foundation.*
import platform.UIKit.*

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.CoroutineScope
import okio.Path.Companion.toPath
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSURL

/** iOS private storage rooted in the app's document and caches containers. */
internal object IosAppStorage {
    val filesDir: String = directory(NSDocumentDirectory)
    val cacheDir: String = directory(NSCachesDirectory)

    fun imageDirectory(): String = "$filesDir/card-faces".also { path ->
        check(NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)) { "Cannot create image directory" }
    }

    fun settings(scope: CoroutineScope): androidx.datastore.core.DataStore<Preferences> =
        PreferenceDataStoreFactory.createWithPath(
            scope = scope,
            produceFile = { "$filesDir/settings.preferences_pb".toPath() },
        )

    fun openDatabase(): WalletDatabase = Room.databaseBuilder<WalletDatabase>(name = "$filesDir/wallet.db")
        .setDriver(BundledSQLiteDriver())
        .addMigrations(*WalletDatabase.MIGRATIONS)
        .build()

    private fun directory(kind: platform.Foundation.NSSearchPathDirectory): String {
        val url = NSFileManager.defaultManager.URLsForDirectory(kind, NSUserDomainMask).first() as NSURL
        val path = requireNotNull(url.path)
        check(NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)) { "Cannot create $path" }
        return path
    }
}
