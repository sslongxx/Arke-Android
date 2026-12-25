package com.lx.manager.core.prefs

import com.lx.manager.core.storage.Entry
import com.lx.manager.core.storage.LocalNode
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryRefTest {

    @Test
    fun entryRefRoundTripsAcrossKinds() {
        val refs = listOf(
            EntryRef(
                key = "local:/storage/emulated/0/DCIM",
                name = "DCIM",
                isDirectory = true,
                kind = EntryRef.Kind.LOCAL,
                path = "/storage/emulated/0/DCIM",
                location = "/storage/emulated/0/DCIM",
            ),
            EntryRef(
                key = "saf:content://tree/1/document/2",
                name = "报告.pdf",
                isDirectory = false,
                kind = EntryRef.Kind.SAF,
                treeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocs",
                segments = listOf("Docs", "报告.pdf"),
                location = "SAF · content://tree/1/document/2",
            ),
            EntryRef(
                key = "remote:sftp://u@host:22/var/log",
                name = "log",
                isDirectory = true,
                kind = EntryRef.Kind.REMOTE,
                path = "sftp://u@host:22/var/log",
                location = "sftp://u@host:22/var/log",
            ),
        )
        assertEquals(refs, decodeEntryRefs(encodeEntryRefs(refs)))
    }

    @Test
    fun malformedRefsAreSkipped() {
        val raw = "[{\"key\":\"\",\"name\":\"x\",\"kind\":\"LOCAL\",\"path\":\"/a\"}," +
            "{\"key\":\"local:/b\",\"name\":\"b\",\"kind\":\"LOCAL\",\"path\":\"/b\"}," +
            "{\"key\":\"saf:x\",\"name\":\"s\",\"kind\":\"SAF\"}," +
            "{\"key\":\"remote:/c\",\"name\":\"c\",\"kind\":\"REMOTE\",\"path\":\"/c\"}]"
        assertEquals(listOf("local:/b", "remote:/c"), decodeEntryRefs(raw).map { it.key })
        assertEquals(emptyList<EntryRef>(), decodeEntryRefs("not json"))
    }

    @Test
    fun pinnedFirstMovesPinnedEntriesToFront() {
        val a = Entry(LocalNode(File("/tmp/a")))
        val b = Entry(LocalNode(File("/tmp/b")))
        val c = Entry(LocalNode(File("/tmp/c")))
        val entries = listOf(a, b, c)
        assertEquals(listOf("c", "a", "b"), pinnedFirst(entries, setOf("local:/tmp/c")).map { it.name })
        assertEquals(entries, pinnedFirst(entries, emptySet()))
        // 置顶项不存在时不改变顺序
        assertEquals(entries, pinnedFirst(entries, setOf("local:/tmp/missing")))
    }

    @Test
    fun fromEntryProducesMatchingKey() {
        val entry = Entry(LocalNode(File("/tmp/docs")))
        val ref = EntryRef.from(entry)
        assertTrue(ref != null)
        assertEquals(entry.node.key, ref!!.key)
        assertEquals(EntryRef.Kind.LOCAL, ref.kind)
        assertEquals("/tmp/docs", ref.path)
    }
}
