package com.shettydev.cardfolio.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PortableSnapshotExporterTest {
    @Test fun permitsOnlyNonCredentialEndpointShapes() {
        val valid = listOf("https://example.test/mcp", "http://192.168.1.1:8088", "https://example.test/")
        valid.forEach { assertEquals(it, PortableSnapshotExporter.checkedRemoteUrl(it)) }
        listOf("https://user:password@example.test/mcp", "https://example.test/mcp?token=secret",
            "https://example.test/mcp#token", "https://example.test/secret", "file:///etc/passwd").forEach {
            assertThrows(Exception::class.java) { PortableSnapshotExporter.checkedRemoteUrl(it) }
        }
    }
}
