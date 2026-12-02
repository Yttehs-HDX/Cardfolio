package com.shettydev.cardfolio

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.RoomDatabase
import com.shettydev.cardfolio.wealthfolio.SecretStore

private val Application.legacySettings by preferencesDataStore("settings")

internal val Application.settings: DataStore<Preferences>
    get() = AppStorage.settings(this)

internal fun requireApplication(): Application = AppStorage.requireApplication()

internal object AppStorage {
    @Volatile private var application: Application? = null
    @Volatile internal var currentActivity: android.app.Activity? = null
        private set
    private val initialized = java.util.concurrent.atomic.AtomicBoolean(false)

    fun initialize(app: Application) {
        application = app
        if (initialized.compareAndSet(false, true)) {
            app.registerActivityLifecycleCallbacks(AppLifecycleCallbacks())
        }
    }

    internal fun requireApplication(): Application =
        checkNotNull(application) { "CardfolioApplication.onCreate() has not run" }

    private class AppLifecycleCallbacks : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: android.app.Activity) { currentActivity = activity }
        override fun onActivityPaused(activity: android.app.Activity) {
            if (currentActivity === activity) currentActivity = null
        }
        override fun onActivityCreated(activity: android.app.Activity, state: android.os.Bundle?) = Unit
        override fun onActivityStarted(activity: android.app.Activity) = Unit
        override fun onActivityStopped(activity: android.app.Activity) = Unit
        override fun onActivitySaveInstanceState(activity: android.app.Activity, state: android.os.Bundle) = Unit
        override fun onActivityDestroyed(activity: android.app.Activity) {
            if (currentActivity === activity) currentActivity = null
        }
    }
    fun openDatabase(context: Context): WalletDatabase =
        openDatabase(context, context.getDatabasePath("wallet.db").absolutePath)

    fun createDatabase(path: String): WalletDatabase = openDatabase(requireApplication(), path)

    private fun openDatabase(context: Context, path: String): WalletDatabase =
        configureDatabase(Room.databaseBuilder(context, WalletDatabase::class.java, path)).build()

    private fun configureDatabase(builder: RoomDatabase.Builder<WalletDatabase>): RoomDatabase.Builder<WalletDatabase> =
        builder.addMigrations(*WalletDatabase.MIGRATIONS).enableMultiInstanceInvalidation()

    fun settings(app: Application): DataStore<Preferences> = app.legacySettings

    fun secrets(context: Context): SecretStore = SecretStore(context)
}
