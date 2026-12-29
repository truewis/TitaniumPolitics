package com.titaniumPolitics.game.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Locale
import java.util.Properties
import kotlin.random.Random

class ReactionSpeechTest {
    @Test
    fun characterBundlesContainDistinctLocalizedVariants() {
        val directory = File("../assets/texts/speechStyles")
        val characters = directory.listFiles()!!.filter { it.name.endsWith(".properties") && !it.name.endsWith("_ko.properties") }
        assertTrue(characters.isNotEmpty())
        try {
            for ((locale, suffix) in listOf(Locale.ENGLISH to "", Locale.KOREAN to "_ko")) {
                ReadOnly.setLocale(locale)
                for (file in characters) {
                    val properties = Properties().apply {
                        File(directory, file.nameWithoutExtension + suffix + ".properties").reader(Charsets.UTF_8).use(::load)
                    }
                    for (direction in listOf("positive", "negative")) {
                        val firstKey = "Reaction-mutuality-$direction-1"
                        val secondKey = "Reaction-mutuality-$direction-2"
                        val first = properties.getProperty(firstKey)
                        val second = properties.getProperty(secondKey)
                        assertTrue(!first.isNullOrBlank(), "${file.name} $suffix $firstKey")
                        assertTrue(!second.isNullOrBlank(), "${file.name} $suffix $secondKey")
                        if (locale == Locale.KOREAN) {
                            assertTrue(first.any { it in '\uAC00'..'\uD7A3' }, "${file.name}: missing Korean text")
                            assertTrue(second.any { it in '\uAC00'..'\uD7A3' }, "${file.name}: missing Korean text")
                        }
                        assertNotEquals(first, second)
                        assertEquals(first, ReadOnly.scriptForCharacter(file.nameWithoutExtension, firstKey))
                        assertEquals(second, ReadOnly.scriptForCharacter(file.nameWithoutExtension, secondKey))
                    }
                }
                for (kind in ReactionKind.values()) {
                    for (direction in listOf("positive", "negative")) {
                        for (variant in 1..2) {
                            assertNotNull(ReadOnly.scriptOrNull("Reaction-${kind.name.lowercase()}-$direction-$variant", "unknown-character"))
                        }
                    }
                }
            }
        } finally {
            ReadOnly.setLocale(Locale.ENGLISH)
        }
    }

    @Test
    fun reactionsSpeakApproximatelyOneQuarterOfTheTimeAndUseBothVariants() {
        ReadOnly.setLocale(Locale.ENGLISH)
        val random = Random(1729)
        val lines = List(20000) { ReactionSpeech.choose("Rui", ReactionKind.MUTUALITY, -1.0, random) }
        val spoken = lines.filterNotNull()
        assertTrue(spoken.size in 4700..5300, "spoken=${spoken.size}")
        val expected = (1..2).map { ReadOnly.scriptForCharacter("Rui", "Reaction-mutuality-negative-$it") }.toSet()
        assertEquals(expected, spoken.toSet())
        assertNull(ReactionSpeech.choose("Rui", ReactionKind.HEALTH, 0.0, random))
    }
}
