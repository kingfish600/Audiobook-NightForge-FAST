package com.forge.nightforgefast

import com.forge.nightforgefast.util.TextOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextOpsTest {

    @Test
    fun `chunks never exceed max length and keep sentences whole`() {
        val text = "This is the first sentence. Here comes another one! " +
            "And a third, with a comma, just to be safe. A question follows? Yes."
        val chunks = TextOps.splitIntoChunks(text, maxLen = 60)
        assertTrue(chunks.isNotEmpty())
        chunks.forEach { assertTrue("too long: $it", it.length <= 60) }
        assertEquals(text.replace(Regex("\\s+"), " ").trim(),
            chunks.joinToString(" ").replace(Regex("\\s+"), " ").trim())
    }

    @Test
    fun `endsSentence detects real sentence ends only`() {
        assertTrue(TextOps.endsSentence("He left."))
        assertTrue(TextOps.endsSentence("Are you sure?"))
        assertTrue(TextOps.endsSentence("Watch out!"))
        assertTrue(TextOps.endsSentence("She said \"Go.\""))
        assertTrue(TextOps.endsSentence("(It was late.)"))
        assertTrue(TextOps.endsSentence("你好。"))
        assertTrue(!TextOps.endsSentence("Mr."))
        assertTrue(!TextOps.endsSentence("see the U.S."))
        assertTrue(!TextOps.endsSentence("e.g."))
        assertTrue(!TextOps.endsSentence("a partial phrase"))
        assertTrue(!TextOps.endsSentence(""))
    }

    @Test
    fun `oversized sentence is hard split`() {
        val monster = (1..200).joinToString(" ") { "word$it" }
        val chunks = TextOps.splitIntoChunks(monster, maxLen = 80)
        assertTrue(chunks.size > 2)
        chunks.forEach { assertTrue(it.length <= 80) }
    }
}
