package com.titaniumPolitics.game

import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.Intercept
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

class InterceptSpeechTest {
    @Test
    fun `interceptions use localized character-specific lines and retain the default fallback`() {
        val characters = listOf(
            "Alina", "Astinomis", "ctrler", "Eugene", "Hans", "Krailin", "Lynn",
            "Maisarah", "observer", "Peiyu", "Rui", "Salvor", "Sasha", "Vaeme"
        )
        try {
            for (locale in listOf(Locale.ENGLISH, Locale.KOREAN)) {
                ReadOnly.setLocale(locale)
                val fallback = ReadOnly.scriptForCharacter(null, "Intercept")
                val lines = characters.map { name ->
                    val line = Intercept(name, "infrastructureHeadquarters").generateSpeech()
                    assertTrue(line.isNotBlank(), "$locale: $name")
                    assertNotEquals(fallback, line, "$locale: $name")
                    line
                }
                assertEquals(characters.size, lines.toSet().size, "$locale")
                assertEquals(fallback, Intercept("no-speech-style", "infrastructureHeadquarters").generateSpeech())
            }
        } finally {
            ReadOnly.setLocale(Locale.ENGLISH)
        }
    }
}
