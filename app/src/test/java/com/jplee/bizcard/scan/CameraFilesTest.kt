package com.jplee.bizcard.scan

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class CameraFilesTest {
    @get:Rule val files = TemporaryFolder()
    private fun store() = CameraFiles(files.root.resolve("camera"))

    @Test fun cancelRemovesPhotoEvenWhenCameraAlreadyWroteData() {
        val camera = store()
        val file = camera.prepare()
        file.writeText("camera output")
        camera.cancel(file.name)
        assertFalse(file.exists())
        assertNull(camera.pending())
    }

    @Test fun emptyOrInvalidResultCannotBeSaved() {
        val camera = store()
        val empty = camera.prepare()
        assertTrue(runCatching { camera.confirm(empty.name) { true } }.exceptionOrNull() is IOException)
        val bad = camera.prepare()
        bad.writeText("bad")
        assertTrue(runCatching { camera.confirm(bad.name) { false } }.exceptionOrNull() is IOException)
        assertNull(camera.pending())
        assertFalse(bad.exists())
    }

    @Test fun confirmedPhotoSurvivesRestartAndCannotBeOverwritten() {
        val camera = store()
        val file = camera.prepare()
        val bytes = ByteArray(234567) { it.toByte() }
        file.writeBytes(bytes)
        camera.confirm(file.name) { true }
        camera.cancel(file.name)
        assertTrue(runCatching { store().prepare() }.isFailure)
        val pending = requireNotNull(store().pending())
        assertArrayEquals(bytes, pending.readBytes())
        assertTrue(CameraFiles.matches(pending, bytes.inputStream()))
        assertFalse(CameraFiles.matches(pending, bytes.copyOf(10000).inputStream()))
        bytes[1024]++
        assertFalse(CameraFiles.matches(pending, bytes.inputStream()))
    }

    @Test fun abandonedCameraOutputIsNotRecoveredAsConfirmed() {
        val first = store().prepare()
        first.writeText("unconfirmed")
        assertNull(store().pending())
        val next = store().prepare()
        assertFalse(first.exists())
        assertNotEquals(first.name, next.name)
        assertTrue(next.exists())
    }

    @Test fun cancellationAndConfirmationAreLimitedToCameraNames() {
        val camera = store()
        camera.prepare()
        val other = files.newFile("keep.jpg")
        camera.cancel("../keep.jpg")
        assertTrue(runCatching { camera.confirm("../keep.jpg") { true } }.isFailure)
        assertTrue(other.exists())
    }
}
