package com.shettydev.cardfolio

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
class SandboxIsolationTest {
    @Test fun targetStorageBelongsToSandbox() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(context.packageName in setOf("com.shettydev.cardfolio.sandbox", "com.shettydev.cardfolio.safetycheck"))
        assertEquals(context.packageName, InstrumentationRegistry.getInstrumentation().targetContext.packageName)
        val root = context.dataDir.canonicalFile
        assertTrue(root.path.endsWith("/" + context.packageName))
        listOf(context.getDatabasePath("wallet.db"), File(context.filesDir, "datastore/settings.preferences_pb"),
            File(context.filesDir, "card-faces"), File(root, "shared_prefs/wealthfolio_secrets.xml"))
            .forEach { assertTrue(it.canonicalPath.startsWith(root.path + "/")) }
    }

    @Test fun packagedBackupRulesExcludeCredentials() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        val rules = context.resources.getXml(R.xml.data_extraction_rules)
        val exclusions = mutableSetOf<String>()
        var section = ""
        rules.use { parser ->
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) {
                    if (parser.name == "cloud-backup" || parser.name == "device-transfer") section = parser.name
                    if (parser.name == "exclude" && parser.getAttributeValue(null, "domain") == "sharedpref" &&
                        parser.getAttributeValue(null, "path") == "wealthfolio_secrets.xml") exclusions += section
                }
            }
        }
        assertEquals(setOf("cloud-backup", "device-transfer"), exclusions)
    }
}
