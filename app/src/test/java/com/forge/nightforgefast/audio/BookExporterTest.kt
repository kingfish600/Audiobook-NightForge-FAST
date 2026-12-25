package com.forge.nightforgefast.audio

import org.junit.Assert.assertEquals
import org.junit.Test

/** Export destination labels shown before the buttons and in the snackbars. */
class BookExporterTest {

    @Test
    fun defaultDestinationIsTheMusicFolder() {
        assertEquals(
            "Music/Audiobook NightForge/smoke-book",
            BookExporter.destinationLabel("smoke-book", null),
        )
        assertEquals(
            "Music/Audiobook NightForge/By Salt_ By Sea_ By Light of Stars",
            BookExporter.defaultMusicFolder("By Salt, By Sea, By Light of Stars"),
        )
    }

    @Test
    fun customDestinationIsRootFolderPlusBookSubfolder() {
        assertEquals(
            "Documents/smoke-book",
            BookExporter.destinationLabel("smoke-book", "Documents"),
        )
    }

    @Test
    fun emptyTitleFallsBackToBook() {
        assertEquals("Music/Audiobook NightForge/book", BookExporter.defaultMusicFolder("   "))
    }

    @Test
    fun longTitleIsCappedAt64Characters() {
        val folder = BookExporter.defaultMusicFolder("A".repeat(100))
        assertEquals("Music/Audiobook NightForge/".length + 64, folder.length)
    }
}
