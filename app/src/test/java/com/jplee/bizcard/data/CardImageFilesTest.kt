package com.jplee.bizcard.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CardImageFilesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun cardsDir(): File = File(tmp.root, "files/cards").apply { mkdirs() }

    @Test
    fun isInside_fileInCardsDir() {
        val dir = cardsDir()
        assertTrue(CardImageFiles.isInside(dir, File(dir, "a.jpg").path))
        assertTrue(CardImageFiles.isInside(dir, File(dir, "sub/b.jpg").path))
    }

    @Test
    fun isInside_rejectsOutsideAndTraversal() {
        val dir = cardsDir()
        assertFalse(CardImageFiles.isInside(dir, File(tmp.root, "files/other.jpg").path))
        assertFalse(CardImageFiles.isInside(dir, File(dir, "../other.jpg").path))
        assertFalse(CardImageFiles.isInside(dir, File(tmp.root, "files/cards-evil/a.jpg").path))
        assertFalse(CardImageFiles.isInside(dir, dir.path))
        assertFalse(CardImageFiles.isInside(dir, ""))
    }

    @Test
    fun deleteIfInside_deletesOnlyInsideFiles() {
        val dir = cardsDir()
        val inside = File(dir, "card.jpg").apply { writeText("x") }
        val outside = File(tmp.root, "files/keep.jpg").apply { writeText("x") }

        assertTrue(CardImageFiles.deleteIfInside(dir, inside.path))
        assertFalse(inside.exists())

        assertFalse(CardImageFiles.deleteIfInside(dir, outside.path))
        assertTrue(outside.exists())

        assertFalse(CardImageFiles.deleteIfInside(dir, null))
        assertFalse(CardImageFiles.deleteIfInside(dir, File(dir, "missing.jpg").path))
    }
}
