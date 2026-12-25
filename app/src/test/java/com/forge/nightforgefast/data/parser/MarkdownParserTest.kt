package com.forge.nightforgefast.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class MarkdownParserTest {

    @Test
    fun headingsBecomeChaptersAndInlineMarkupIsStripped() {
        val md = """
            # The Book

            Intro paragraph with **bold**, *italic* and `code`.

            ## Chapter 1

            First chapter text with a [link](https://example.com/page).

            ## Chapter 2

            Second chapter with an image ![alt](pic.png) and ~~strike~~.
        """.trimIndent()

        val parsed = MarkdownParser.parseText(md)

        assertEquals(listOf("The Book", "Chapter 1", "Chapter 2"), parsed.chapters.map { it.title })
        assertEquals("Intro paragraph with bold, italic and code.", parsed.chapters[0].text)
        assertEquals("First chapter text with a link.", parsed.chapters[1].text)
        assertEquals("Second chapter with an image and strike.", parsed.chapters[2].text)
    }

    @Test
    fun frontMatterAndFencedCodeAreDropped() {
        val md = "---\ntitle: Ignore me\ntags: [a, b]\n---\n\n" +
            "# Real Title\n\nBefore code.\n\n" +
            "```kotlin\nval secret = 1\n```\n\nAfter code.\n\n" +
            "## Second\n\nBody two.\n"

        val parsed = MarkdownParser.parseText(md)

        assertEquals(listOf("Real Title", "Second"), parsed.chapters.map { it.title })
        assertEquals("Before code.\n\nAfter code.", parsed.chapters[0].text)
        assertEquals("Body two.", parsed.chapters[1].text)
        val all = parsed.chapters.joinToString(" ") { it.text }
        assertFalse(all.contains("secret"))
        assertFalse(all.contains("Ignore me"))
    }

    @Test
    fun textBeforeTheFirstHeadingStaysWithTheFirstChapter() {
        val md = """
            Preface text before any heading.

            ## Chapter 1

            One.

            ## Chapter 2

            Two.
        """.trimIndent()

        val parsed = MarkdownParser.parseText(md)

        assertEquals(listOf("Chapter 1", "Chapter 2"), parsed.chapters.map { it.title })
        assertEquals("Preface text before any heading.\n\nOne.", parsed.chapters[0].text)
        assertEquals("Two.", parsed.chapters[1].text)
    }

    @Test
    fun blockPrefixesEntitiesAndHtmlAreCleanedWithoutChapters() {
        val md = """
            A *simple* line with **bold** and [a link](https://x.y).

            Second line: 1 < 2 &amp; 3 > 2 with <b>html</b>.

            > A quote with `code`.
            - A list item
            1. Numbered item
        """.trimIndent()

        val parsed = MarkdownParser.parseText(md)

        // No two headings: falls back to TxtParser's part splitting.
        val all = parsed.chapters.joinToString("\n") { it.text }
        assertTrue(all.contains("A simple line with bold and a link."))
        assertTrue(all.contains("1 < 2 & 3 > 2 with html."))
        assertTrue(all.contains("A quote with code."))
        assertTrue(all.contains("A list item"))
        assertTrue(all.contains("Numbered item"))
        assertFalse(all.contains("https://"))
    }

    @Test
    fun singleHeadingFallsBackToTxtChapterHeuristics() {
        val md = """
            # My Book

            Chapter 1
            Hello there.

            Chapter 2
            World.
        """.trimIndent()

        val parsed = MarkdownParser.parseText(md)

        assertEquals(listOf("Chapter 1", "Chapter 2"), parsed.chapters.map { it.title })
        assertEquals("Hello there.", parsed.chapters[0].text)
        assertEquals("World.", parsed.chapters[1].text)
    }

    @Test
    fun fileTitleComesFromFilename() {
        val dir = File.createTempFile("md-test", "").apply {
            delete()
            mkdirs()
        }
        try {
            val f = File(dir, "my-story.md")
            f.writeText("# Ignored Title\n\nBody one.\n\n## Next\n\nBody two.\n")
            val parsed = MarkdownParser.parse(f)
            assertEquals("my-story", parsed.title)
            assertEquals(2, parsed.chapters.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun emptyMarkdownIsRejected() {
        try {
            MarkdownParser.parseText("---\ntitle: x\ntags: [a]\n---\n\n```\ncode only\n```\n")
            fail("expected empty markdown to be rejected")
        } catch (t: IllegalArgumentException) {
            assertTrue(t.message.orEmpty().contains("no readable content"))
        }
    }
}
