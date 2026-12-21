package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.graphics.g2d.TextureAtlas.TextureAtlasData
import com.titaniumPolitics.game.core.InformationType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class MeetingInformationVisualsTest {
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
