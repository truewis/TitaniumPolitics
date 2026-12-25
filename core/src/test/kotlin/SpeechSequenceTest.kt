package com.titaniumPolitics.game.ui.widget

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class SpeechSequenceTest {
    @Test
    fun `successive lines remain visible until the sequence finishes`() {
        val events = mutableListOf<String>()
        val sequence = SpeechSequence<String>({ events.add("show:$it") }, { events.add("hide") })
        sequence.start(listOf("first", "second")) { events.add("complete") }
        events.clear()

        sequence.advance()
        assertEquals(listOf("show:second"), events)
        sequence.advance()
        sequence.advance()
        assertEquals(listOf("show:second", "hide", "complete"), events)
    }

    @Test
    fun `cancellation and replacement complete each sequence once`() {
        val events = mutableListOf<String>()
        val sequence = SpeechSequence<String>({ events.add("show:$it") }, { events.add("hide") })
        sequence.start(listOf("first", "unused")) { events.add("first done") }
        sequence.start(listOf("replacement")) { events.add("replacement done") }
        sequence.cancel()
        sequence.cancel()
        sequence.advance()

        assertEquals(1, events.count { it == "first done" })
        assertEquals(1, events.count { it == "replacement done" })
        assertEquals(0, events.count { it == "show:unused" })
    }

    @Test
    fun `empty sequence completes immediately`() {
        val events = mutableListOf<String>()
        val sequence = SpeechSequence<String>({ events.add("show:$it") }, { events.add("hide") })
        sequence.start(emptyList()) { events.add("complete") }
        assertEquals(1, events.count { it == "complete" })
        assertEquals(0, events.count { it.startsWith("show:") })
    }

    @Test
    fun `failed line presentation releases the waiting caller`() {
        var completions = 0
        var reported: Throwable? = null
        val failure = IllegalStateException("presentation failed")
        val sequence = SpeechSequence<String>({ throw failure }, {})
        assertThrows(IllegalStateException::class.java) {
            sequence.start(listOf("line")) { error ->
                reported = error
                completions++
            }
        }
        sequence.cancel()
        assertEquals(1, completions)
        assertSame(failure, reported)
    }
}
