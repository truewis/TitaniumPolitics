package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.graphics.g2d.TextureAtlas.TextureAtlasData
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.ReadOnly
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Locale

class MeetingInformationVisualsTest {
    @Test
    fun meetingInformationAndAgendaTextAreLocalizedForEveryType() {
        try {
            for (locale in listOf(Locale.ENGLISH, Locale.KOREAN)) {
                ReadOnly.setLocale(locale)
                InformationType.values().forEach { type ->
                    val description = MeetingInformationVisuals.description(Information(type = type, amount = 17))
                    assertTrue(description.contains(ReadOnly.prop("InfoBubbleUI-type-$type")), "$locale $type")
                    assertTrue(!description.contains("Unknown property"), "$locale $type: $description")
                }
                AgendaType.values().forEach { type ->
                    val agenda = MeetingAgenda(type, "author")
                    assertTrue(!AgendaPresentation.title(agenda).contains("Unknown property"), "$locale $type title")
                    assertTrue(!AgendaPresentation.description(agenda).contains("Unknown property"), "$locale $type description")
                }
            }
        } finally {
            ReadOnly.setLocale(Locale.ENGLISH)
        }
    }

    @Test
    fun informationIncludesLocalizedSubjectsAndRecordedAmount() {
        try {
            ReadOnly.setLocale(Locale.KOREAN)
            val info = Information(type = InformationType.PARTY_MUTUALITY, amount = 17, tgtParty = "First", auxParty = "Second")
            val description = MeetingInformationVisuals.description(info)
            assertTrue(description.contains("First"))
            assertTrue(description.contains("Second"))
            assertTrue(description.contains("17"))
            assertTrue(!description.contains("Unknown property"))
        } finally {
            ReadOnly.setLocale(Locale.ENGLISH)
        }
    }

    @Test
    fun allInformationTypesHaveDistinctRegisteredIcons() {
        val atlasFile = FileHandle(File("../assets/skin/titaniumSkin.atlas"))
        val atlas = TextureAtlasData(atlasFile, atlasFile.parent(), false)
        val regions = atlas.regions.map { it.name }.toSet()
        val icons = InformationType.values().map(MeetingInformationVisuals::icon)

        assertEquals(InformationType.values().size, icons.toSet().size)
        assertTrue(regions.containsAll(icons))
        assertTrue(MeetingInformationVisuals.UNKNOWN_ICON in regions)
        assertTrue(MeetingInformationVisuals.UNKNOWN_ICON !in icons)
    }

    @Test
    fun alphaWaveTravelsAlongTheArmAndRepeats() {
        val period = MeetingInformationVisuals.FLOW_PERIOD
        val start = MeetingInformationVisuals.armAlpha(0f, 0f)
        val quarter = MeetingInformationVisuals.armAlpha(0.25f, 0f)
        assertTrue(start > quarter)
        assertEquals(start, MeetingInformationVisuals.armAlpha(0.25f, period / 4f), 0.0001f)
        assertEquals(quarter, MeetingInformationVisuals.armAlpha(0.25f, period), 0.0001f)
        for (i in 0..100) {
            val alpha = MeetingInformationVisuals.armAlpha(i / 100f, period / 3f)
            assertTrue(alpha in 0f..1f)
        }
    }
}
