package com.shettydev.cardfolio

import android.app.Application
import android.os.Bundle
import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.test.runner.AndroidJUnitRunner
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes

class SandboxTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle) {
        val allowed = when (targetContext.packageName) {
            "com.shettydev.cardfolio.sandbox" -> Build.HARDWARE in setOf("ranchu", "goldfish")
            "com.shettydev.cardfolio.safetycheck" -> Build.MODEL == "PJF110" && Build.HARDWARE !in setOf("ranchu", "goldfish")
            else -> false
        }
        check(allowed) { "Instrumented tests require the designated isolated application and device" }
        val data = targetContext.dataDir
        check(listOf("databases", "shared_prefs", "files/card-faces", "files/datastore").none {
            val path = File(data, it)
            val attributes = try {
                Files.readAttributes(path.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) { null }
            attributes != null && (!attributes.isDirectory || path.listFiles()?.isNotEmpty() != false)
        }) { "Instrumented tests require a fresh sandbox with no existing data" }
        val app = targetContext.applicationContext as Application
        val db = AppStorage.openDatabase(app)
        try {
            runBlocking {
                db.walletDao().insertProfile(Profile("default", "Test").toEntity())
                app.settings.edit { it[CURRENT_PROFILE] = "default" }
            }
        } finally {
            db.close()
        }
        TestLocale.forceChinese(targetContext)
        super.onCreate(arguments)
    }
}
