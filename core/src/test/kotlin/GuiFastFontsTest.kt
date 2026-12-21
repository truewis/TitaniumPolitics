package com.titaniumPolitics.game

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class GuiFastFontsTest {
    @Test
    fun fastFontsCoverEveryFontReferencedByTheSkin() {
        val skin = File("../assets/skin/titaniumSkin.skin").readText()
        val referencedFonts = Regex("""(?m)^\s*(?:font|titleFont):\s*(\S+)\s*$""")
            .findAll(skin)
            .map { it.groupValues[1] }
            .toSet()

        assertTrue(referencedFonts.isNotEmpty())
        assertEquals(referencedFonts, EntryClass.fastFontSizes.keys)
        assertEquals(20f, EntryClass.fastFontSizes.getValue("fixedsys"))
        assertTrue(EntryClass.fastFontSizes.filterKeys { it != "fixedsys" }.values.all { it == 75f })
    }
}
