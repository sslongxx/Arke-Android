package com.arke.android.core.storage

import com.arke.android.core.files.*
import com.arke.android.core.prefs.*
import com.arke.android.core.media.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageVolumesTest {
    private val sd = VolumeInfo("/storage/1A2B-3C4D", "SD 卡")
    private val usb = VolumeInfo("/storage/5E6F-7A8B", "USB 存储设备")

    @Test
    fun unchangedSnapshotProducesNoEvents() {
        assertTrue(VolumeDiff.compute(emptyList(), emptyList()).isEmpty())
        assertTrue(VolumeDiff.compute(listOf(sd, usb), listOf(sd, usb)).isEmpty())
    }

    @Test
    fun mountedVolumeIsReported() {
        val changes = VolumeDiff.compute(emptyList(), listOf(sd))
        assertEquals(listOf(VolumeChange.Mounted(sd)), changes)
    }

    @Test
    fun unmountedVolumeKeepsItsOldLabel() {
        val changes = VolumeDiff.compute(listOf(sd, usb), listOf(usb))
        assertEquals(listOf(VolumeChange.Unmounted(sd)), changes)
    }

    @Test
    fun swapReportsBothSides() {
        val changes = VolumeDiff.compute(listOf(sd), listOf(usb))
        assertEquals(
            listOf(VolumeChange.Unmounted(sd), VolumeChange.Mounted(usb)),
            changes,
        )
    }

    @Test
    fun pruneStackRemovesPlacesOnDetachedVolume() {
        val folder = Place.Folder(LocalNode(java.io.File("/storage/1A2B-3C4D/DCIM")))
        val deep = Place.Folder(LocalNode(java.io.File("/storage/1A2B-3C4D/DCIM/Camera")))
        val internal = Place.Folder(LocalNode(java.io.File("/storage/emulated/0/Download")))

        val kept = pruneVolumeFromStack(listOf(Place.Volumes, folder, deep), sd.path)
        assertEquals(listOf(Place.Volumes), kept)

        // jumpTo 建出来的链可能整条都在该卷上：全部摘掉后退回「存储位置」
        assertEquals(listOf(Place.Volumes), pruneVolumeFromStack(listOf(folder, deep), sd.path))

        // 卷只是更早的历史位置：只摘掉它，当前所在的其他目录保留
        assertEquals(
            listOf(Place.Volumes, internal),
            pruneVolumeFromStack(listOf(Place.Volumes, folder, internal), sd.path),
        )
    }

    @Test
    fun pruneStackKeepsUnrelatedStacksUnchanged() {
        val internal = Place.Folder(LocalNode(java.io.File("/storage/emulated/0/Download")))
        val stack = listOf(Place.Volumes, internal)
        assertTrue(pruneVolumeFromStack(stack, sd.path) === stack)
    }

    @Test
    fun pathContainmentRespectsSeparators() {
        assertTrue(isPathUnder("/storage/1A2B-3C4D", "/storage/1A2B-3C4D"))
        assertTrue(isPathUnder("/storage/1A2B-3C4D/DCIM/Camera", "/storage/1A2B-3C4D"))
        assertTrue(isPathUnder("/storage/1A2B-3C4D/DCIM", "/storage/1A2B-3C4D/"))
        assertFalse(isPathUnder("/storage/1A2B-3C4D2", "/storage/1A2B-3C4D"))
        assertFalse(isPathUnder("/storage/1A2B-3C4D2/DCIM", "/storage/1A2B-3C4D"))
        assertFalse(isPathUnder("/storage/emulated/0", "/storage/1A2B-3C4D"))
        assertFalse(isPathUnder("/storage/1A2B-3C4D", ""))
    }
}
