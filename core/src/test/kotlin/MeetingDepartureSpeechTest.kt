package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.LeaveMeeting
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Locale
import java.util.Properties

class MeetingDepartureSpeechTest {
    @Test
    fun departuresUseLocalizedCharacterLinesWithDefaultFallback() {
        val directory = File("../assets/texts/speechStyles")
        val characters = directory.listFiles()!!.filter { it.name.endsWith(".properties") && !it.name.endsWith("_ko.properties") }
        assertTrue(characters.isNotEmpty())
        try {
            for ((locale, suffix) in listOf(Locale.ENGLISH to "", Locale.KOREAN to "_ko")) {
                ReadOnly.setLocale(locale)
                val fallback = ReadOnly.scriptForCharacter(null, "LeaveMeeting")
                val lines = characters.map { file ->
                    val properties = Properties().apply {
                        File(directory, file.nameWithoutExtension + suffix + ".properties").reader(Charsets.UTF_8).use(::load)
                    }
                    val expected = properties.getProperty("LeaveMeeting")
                    assertTrue(!expected.isNullOrBlank(), "${file.name}$suffix")
                    if (locale == Locale.KOREAN) {
                        assertTrue(expected.any { it in '\uAC00'..'\uD7A3' }, "${file.name}: missing Korean text")
                    }
                    val actual = LeaveMeeting(file.nameWithoutExtension, "test").generateSpeech()
                    assertEquals(expected, actual)
                    assertNotEquals(fallback, actual)
                    actual
                }
                assertEquals(characters.size, lines.toSet().size)
                assertEquals(fallback, LeaveMeeting("unknown-character", "test").generateSpeech())
            }
        } finally {
            ReadOnly.setLocale(Locale.ENGLISH)
        }
    }
}
