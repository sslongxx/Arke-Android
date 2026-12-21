package com.arke.android.core.remote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteUrlsTest {
    @Test
    fun detectsRemoteSchemes() {
        assertTrue(RemoteUrls.isRemoteUrl("sftp://alice@nas/home/alice"))
        assertTrue(RemoteUrls.isRemoteUrl("https://dav.example.com/files"))
        assertTrue(RemoteUrls.isRemoteUrl("http://nas:8080/dav"))
        assertTrue(RemoteUrls.isRemoteUrl("ftp://nas/pub"))
        assertFalse(RemoteUrls.isRemoteUrl("/storage/emulated/0/DCIM"))
        assertFalse(RemoteUrls.isRemoteUrl("DCIM/2026"))
        assertFalse(RemoteUrls.isRemoteUrl("content://com.android.externalstorage.documents/tree/primary"))
        assertFalse(RemoteUrls.isRemoteUrl("sftp://"))
    }

    @Test
    fun parsesCanonicalPartsAndOmitsDefaultPorts() {
        val parsed = RemoteUrls.parse("SFTP://Alice@NAS.Example.com:22/home/alice/")!!
        assertEquals("sftp", parsed.scheme)
        assertEquals("Alice", parsed.user)
        assertEquals("nas.example.com", parsed.host)
        assertEquals(22, parsed.port)
        assertEquals("/home/alice", parsed.path)

        val https = RemoteUrls.parse("https://dav.example.com/dav/My%20Docs")!!
        assertEquals(443, https.port)
        assertEquals("/dav/My%20Docs", https.path)
        assertEquals("https://dav.example.com", RemoteUrls.origin("https://dav.example.com:443/dav"))

        val port = RemoteUrls.parse("http://nas:8080")!!
        assertEquals(8080, port.port)
        assertEquals("/", port.path)
        assertEquals("http://nas:8080", RemoteUrls.build("http", null, "nas", 8080, "/"))
    }

    @Test
    fun joinsAndWalksParents() {
        val root = "sftp://alice@nas"
        assertEquals("sftp://alice@nas/docs", RemoteUrls.join(root, "docs"))
        assertEquals("sftp://alice@nas/docs/报告 2026.pdf", RemoteUrls.join("sftp://alice@nas/docs", "报告 2026.pdf"))
        assertEquals("sftp://alice@nas/docs", RemoteUrls.parent("sftp://alice@nas/docs/报告 2026.pdf"))
        assertEquals("sftp://alice@nas", RemoteUrls.parent("sftp://alice@nas/docs"))
        assertNull(RemoteUrls.parent(root))
        assertEquals("报告 2026.pdf", RemoteUrls.name("sftp://alice@nas/docs/报告 2026.pdf"))
        assertEquals("nas", RemoteUrls.name(root))
    }

    @Test
    fun normalizesDotsSeparatorsAndTrailingSlashes() {
        assertEquals("/home/alice", RemoteUrls.normalize("/home//alice/"))
        assertEquals("/home/alice", RemoteUrls.normalize("/home/./bob/../alice"))
        assertEquals("/", RemoteUrls.normalize(""))
        assertEquals("/a/b", RemoteUrls.normalize("\\a\\b\\"))
        assertEquals("/", RemoteUrls.normalize("/../../.."))
    }

    @Test
    fun buildsConnectionUrlsAndRoundTripsJson() {
        val connection = RemoteConnection(
            id = "c1",
            label = "家里的 NAS",
            protocol = RemoteProtocol.WEBDAV_HTTPS,
            host = "nas.example.com",
            user = "alice",
            path = "/dav",
            rememberPassword = true,
        )
        assertEquals("https://alice@nas.example.com/dav", connection.rootUrl)
        assertEquals("WebDAV（HTTPS） · alice@nas.example.com", connection.subtitle)

        val restored = RemoteConnection.fromJson(JSONObject(connection.toJson().toString()))!!
        assertEquals(connection, restored)

        val ftp = RemoteConnection(
            id = "c2",
            label = "ftp",
            protocol = RemoteProtocol.FTP,
            host = "nas",
            port = 2121,
            path = "/pub",
            allowInsecure = true,
        )
        assertEquals("ftp://nas:2121/pub", ftp.rootUrl)
        assertTrue(ftp.protocol.needsInsecureConfirm)
        assertFalse(RemoteProtocol.SFTP.needsInsecureConfirm)
        assertNull(RemoteConnection.fromJson(JSONObject("{}")))
    }

    @Test
    fun protocolLookupCoversEveryScheme() {
        for (protocol in RemoteProtocol.entries) {
            assertEquals(protocol, RemoteProtocol.byScheme(protocol.scheme))
            assertEquals(protocol.defaultPort, RemoteUrls.defaultPort(protocol.scheme))
        }
        assertNull(RemoteProtocol.byScheme("smb"))
    }
}
