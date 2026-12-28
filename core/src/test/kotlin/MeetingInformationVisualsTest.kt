package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.graphics.g2d.TextureAtlas.TextureAtlasData
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.MeetingAgenda
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Request
import com.titaniumPolitics.game.core.Resources
import com.titaniumPolitics.game.core.gameActions.Wait
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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
                    for (passed in listOf(true, false)) {
                        val result = AgendaPresentation.resolutionDescription(agenda, passed)
                        assertTrue(!result.contains("Unknown property"), "$locale $type $passed: $result")
                        assertTrue(result.contains(AgendaPresentation.title(agenda)))
                    }
                }
                assertTrue(!ReadOnly.prop("AgendaResolution-passed").contains("Unknown property"))
                assertTrue(!ReadOnly.prop("AgendaResolution-rejected").contains("Unknown property"))
                for (category in listOf("quest", "mission")) {
                    for (outcome in listOf("completed", "failed")) {
                        assertTrue(!ReadOnly.prop("QuestResolution-$category-$outcome").contains("Unknown property"))
                    }
                }
                val questDescription = ReadOnly.prop("QuestResolution-description").format("Quest title", "Quest details")
                assertTrue(questDescription.contains("Quest title") && questDescription.contains("Quest details"))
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
    fun informationRowsShowMetadataButNotDetails() {
        try {
            for (locale in listOf(Locale.ENGLISH, Locale.KOREAN)) {
                ReadOnly.setLocale(locale)
                val info = Information(
                    type = InformationType.RESOURCES,
                    tgtPlace = "market",
                    creationTime = 100,
                    description = "Private detail",
                    resources = Resources("water" to 123.0)
                )
                val lines = MeetingInformationVisuals.listLines(info)
                assertTrue(lines.contains(ReadOnly.prop("InfoBubbleUI-type-RESOURCES")))
                assertTrue(lines.any { it.contains(ReadOnly.placeProp("market")) })
                assertTrue(lines.any { it.contains(GameState.formatTime(100)) })
                assertTrue(lines.none { it.contains("Private detail") || it.contains("123") })
                assertTrue(lines.none { it.contains("Unknown property") })
            }
        } finally {
            ReadOnly.setLocale(Locale.ENGLISH)
        }
    }

    @Test
    fun agendaPortraitTargetsOnlyAnIdentifiablePerson() {
        val agenda = MeetingAgenda(AgendaType.REQUEST, "author")
        agenda.subjectParams["character"] = "subject"
        assertEquals("subject", AgendaPresentation.targetCharacter(agenda))
        agenda.subjectParams.clear()
        agenda.attachedRequest = Request(Wait("actor", "market"), hashSetOf("recipient"))
        assertEquals("recipient", AgendaPresentation.targetCharacter(agenda))
        agenda.attachedRequest = Request(Wait("actor", "market"), hashSetOf("actor", "recipient"))
        assertEquals("actor", AgendaPresentation.targetCharacter(agenda))
        agenda.attachedRequest = Request(Wait("other", "market"), hashSetOf("first", "second"))
        assertNull(AgendaPresentation.targetCharacter(agenda))
    }

    @Test
    fun resolutionDescribesTheRequestedActionAndRecipient() {
        try {
            for (locale in listOf(Locale.ENGLISH, Locale.KOREAN)) {
                ReadOnly.setLocale(locale)
                val agenda = MeetingAgenda(AgendaType.REQUEST, "Rui", attachedRequest =
                    Request(Wait("Rui", "market"), hashSetOf("Rui")))
                val description = AgendaPresentation.resolutionDescription(agenda, true)
                assertTrue(description.contains(ReadOnly.charProp("Rui")))
                assertTrue(description.contains(ReadOnly.placeProp("market")))
                assertTrue(description.contains(ReadOnly.prop("Wait")))
                assertTrue(!description.contains("Unknown property"), description)
            }
        } finally {
            ReadOnly.setLocale(Locale.ENGLISH)
        }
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
