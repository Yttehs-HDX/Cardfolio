package com.shettydev.cardfolio.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RemoteBackupUrlTest {
    @Test fun commonWealthfolioProxyPathsArePreserved() {
        for (url in listOf("https://example.test/wealthfolio", "https://example.test/wealthfolio/mcp")) {
            assertEquals(url, PortableSnapshotExporter.checkedRemoteUrl(url))
        }
    }

    @Test fun credentialComponentsAndUnreviewedPathsAreRejected() {
        for (url in listOf("https://user:password@example.test/mcp", "https://example.test/mcp?token=secret", "https://example.test/token/secret")) {
            assertThrows(IllegalArgumentException::class.java) { PortableSnapshotExporter.checkedRemoteUrl(url) }
        }
    }
}
