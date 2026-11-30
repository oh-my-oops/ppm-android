package dev.ohmyoops.ppm.state.remotedesktop

import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteDesktopSoftKeyboardTest {

    private val p = KEYBOARD_PADDING

    /** Each message as a short token: `t:<text>` or `<code>↓`/`<code>↑`. */
    private fun tokens(msgs: List<JsonElement>): List<String> = msgs.map { m ->
        when (m["type"].string) {
            "text" -> "t:${m["text"].string}"
            "key" -> "${m["code"].string}${if (m["down"].bool == true) "↓" else "↑"}"
            else -> "?"
        }
    }

    private fun rig(combo: Boolean = false): Pair<SoftKeyboardForwarder, MutableList<JsonElement>> {
        val sent = mutableListOf<JsonElement>()
        return SoftKeyboardForwarder({ sent += it }, { combo }) to sent
    }

    @Test
    fun `every letter of a composing word goes out at once, in order`() {
        val (kb, sent) = rig()
        kb.reset()
        assertNull(kb.input("${p}h", composing = true))
        assertEquals(listOf("t:h"), tokens(sent))
        assertNull(kb.input("${p}he", composing = true))
        assertNull(kb.input("${p}hel", composing = true))
        assertEquals(listOf("t:h", "t:e", "t:l"), tokens(sent))
    }

    @Test
    fun `a Telex rewrite inside a composition becomes Backspaces then the new characters`() {
        val (kb, sent) = rig()
        kb.input("${p}vie", composing = true)
        sent.clear()
        kb.input("${p}viee", composing = true)
        assertEquals(listOf("t:e"), tokens(sent))
        sent.clear()
        // "viee" → "viê": one e went, the other became ê
        kb.input("${p}viê", composing = true)
        assertEquals(listOf("Backspace↓", "Backspace↑", "Backspace↓", "Backspace↑", "t:ê"), tokens(sent))
        sent.clear()
        // autocorrect "helo" → "hello " on commit
        kb.input("${p}viêt helo", composing = false)
        sent.clear()
        kb.input("${p}viêt hello ", composing = false)
        assertEquals(listOf("Backspace↓", "Backspace↑", "t:lo "), tokens(sent))
    }

    @Test
    fun `Backspace in a field that looks empty deletes padding and reaches the host, and the padding refills`() {
        val (kb, sent) = rig()
        var value = kb.reset()
        repeat(5) {
            value = value.dropLast(1)
            val rewrite = kb.input(value, composing = false)
            if (rewrite != null) value = rewrite
        }
        assertEquals(List(5) { listOf("Backspace↓", "Backspace↑") }.flatten(), tokens(sent))
        // After the fifth (3 left < 4) the buffer started over
        assertEquals(p, value)
    }

    @Test
    fun `the buffer is never rewritten mid-composition, and starts over once it grows long`() {
        val (kb, _) = rig()
        kb.reset()
        assertNull(kb.input("​​ab", composing = true))
        val long = p + "a".repeat(201)
        assertNull(kb.input(long, composing = true))
        assertEquals(p, kb.input(long, composing = false))
    }

    @Test
    fun `an emoji is deleted with one Backspace and a surrogate pair is never split`() {
        val (kb, sent) = rig()
        kb.input("${p}a😀", composing = false)
        sent.clear()
        kb.input("${p}a", composing = false)
        assertEquals(listOf("Backspace↓", "Backspace↑"), tokens(sent))
        assertEquals(TextDiff(1, "😁"), textDiff("😀", "😁"))
    }

    @Test
    fun `a line break from the IME is an Enter key between the text around it`() {
        val (kb, sent) = rig()
        kb.input("${p}ab\ncd", composing = false)
        assertEquals(listOf("t:ab", "Enter↓", "Enter↑", "t:cd"), tokens(sent))
    }

    @Test
    fun `with a sticky modifier held a typed letter or digit is its key code`() {
        val (kb, sent) = rig(combo = true)
        kb.input("${p}c", composing = false)
        assertEquals(listOf("KeyC↓", "KeyC↑"), tokens(sent))
        sent.clear()
        kb.input("${p}c7", composing = false)
        assertEquals(listOf("Digit7↓", "Digit7↑"), tokens(sent))
        sent.clear()
        // Not a single chord-able character: text as usual
        kb.input("${p}c7é", composing = false)
        assertEquals(listOf("t:é"), tokens(sent))
        assertEquals("KeyA", codeForChar("a"))
        assertEquals("KeyA", codeForChar("A"))
        assertEquals("Space", codeForChar(" "))
        assertNull(codeForChar("é"))
    }

    @Test
    fun `a long commit is chunked on code points without truncation`() {
        val (kb, sent) = rig()
        val emojiAt511 = "a".repeat(511) + "😀" + "b"
        kb.input(p + emojiAt511, composing = false)
        val texts = sent.map { it["text"].string!! }
        assertEquals(listOf("a".repeat(511) + "😀", "b"), texts)
    }
}
