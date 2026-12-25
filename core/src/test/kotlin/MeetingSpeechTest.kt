package com.titaniumPolitics.game.ui.meeting

import com.titaniumPolitics.game.core.SpeechInterpreter.SpeechLine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MeetingSpeechTest {
    @Test
    fun `every listener and speech bubble fits within its scrollable column`() {
        for (count in 1..100) {
            val height = ListenerColumnLayout.height(count)
            for (index in 0 until count) {
                val y = ListenerColumnLayout.portraitY(count, index)
                assertTrue(y >= 0f, "count=$count index=$index")
                assertTrue(y + ListenerColumnLayout.SPEECH_HEIGHT <= height, "count=$count index=$index")
                assertTrue(ListenerColumnLayout.SPEECH_HEIGHT <= ListenerColumnLayout.VIEWPORT_HEIGHT)
            }
        }
    }

    @Test
    fun `consecutive lines from the same speaker share a sequence`() {
        val first = SpeechLine("speaker", "first", 0.5f)
        val second = SpeechLine("speaker", "second", 2f)
        val reply = SpeechLine("interceptor", "reply")
        val third = SpeechLine("speaker", "third")

        assertEquals(listOf(listOf(first, second), listOf(reply), listOf(third)),
            groupSpeechBySpeaker(listOf(first, second, reply, third)))
    }

    @Test
    fun `an empty script has no sequences`() {
        assertTrue(groupSpeechBySpeaker(emptyList()).isEmpty())
    }

    @Test
    fun `interceptor is selected by identity before and after speaker changes`() {
        data class Portrait(var character: String)
        val mainPortrait = Portrait("speaker")
        val sidePortrait = Portrait("interceptor")
        fun target(name: String) = findSpeechTarget(name, mainPortrait, listOf(sidePortrait)) { it.character }

        assertSame(sidePortrait, target("interceptor"))
        mainPortrait.character = "interceptor"
        sidePortrait.character = "speaker"
        assertSame(mainPortrait, target("interceptor"))
        assertSame(sidePortrait, target("speaker"))
        assertNull(target("absent"))
    }
}
