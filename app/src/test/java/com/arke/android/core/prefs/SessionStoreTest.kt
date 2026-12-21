package com.arke.android.core.prefs

import com.arke.android.core.storage.*
import com.arke.android.core.files.*
import com.arke.android.core.media.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SessionStoreTest {
    private val local = PlaceRef(label = "内部存储", path = "/storage/emulated/0")
    private val dcim = PlaceRef(label = "DCIM", path = "/storage/emulated/0/DCIM")
    private val saf = PlaceRef(
        label = "文档",
        path = "",
        treeUri = "content://com.android.externalstorage.documents/tree/primary%3ADocuments",
        segments = listOf("sub"),
    )

    @Test
    fun roundTripPreservesTabsStacksAndSelection() {
        val session = SavedSession(
            tabs = listOf(
                SavedTab(
                    panes = listOf(
                        SavedPane(
                            stack = listOf(SavedPlace.Volumes, SavedPlace.Folder(local), SavedPlace.Folder(dcim)),
                            selectedKeys = setOf("local:/storage/emulated/0/DCIM/a.jpg"),
                        ),
                        SavedPane(stack = listOf(SavedPlace.Folder(saf), SavedPlace.Volumes)),
                    ),
                    activePane = 1,
                ),
                SavedTab(panes = listOf(SavedPane())),
            ),
            activeTab = 1,
            dualMode = true,
            showHidden = true,
        )
        assertEquals(session, SessionStore.decode(SessionStore.encode(session)))
    }

    @Test
    fun blankAndCorruptDataReturnNull() {
        assertNull(SessionStore.decode(null))
        assertNull(SessionStore.decode(""))
        assertNull(SessionStore.decode("not json"))
        assertNull(SessionStore.decode("{\"tabs\":[]}"))
        assertNull(SessionStore.decode("{\"tabs\":[{\"panes\":[]}]}"))
    }

    @Test
    fun emptyStackFallsBackToVolumes() {
        val decoded = SessionStore.decode("""{"tabs":[{"panes":[{"stack":[]}]}]}""")
        assertNotNull(decoded)
        assertEquals(listOf(SavedPlace.Volumes), decoded!!.tabs.single().panes.single().stack)
        assertEquals(0, decoded.activeTab)
        assertEquals(false, decoded.dualMode)
    }

    @Test
    fun outOfRangeIndexesAreClamped() {
        val raw = """{"activeTab":9,"tabs":[
            {"activePane":5,"panes":[{"stack":[{"volumes":true}]},{"stack":[{"volumes":true}]}]},
            {"panes":[{"stack":[{"volumes":true}]}]}
        ]}"""
        val decoded = SessionStore.decode(raw)!!
        assertEquals(1, decoded.activeTab)
        assertEquals(1, decoded.tabs.first().activePane)
    }

    @Test
    fun invalidPlaceEntriesAreSkipped() {
        val raw = """{"tabs":[{"panes":[{"stack":[{"label":"","path":""},{"label":"DCIM","path":"/storage/emulated/0/DCIM"}]}]}]}"""
        val decoded = SessionStore.decode(raw)!!
        val stack = decoded.tabs.single().panes.single().stack
        assertEquals(1, stack.size)
        assertEquals(SavedPlace.Folder(dcim), stack.single())
    }
}
