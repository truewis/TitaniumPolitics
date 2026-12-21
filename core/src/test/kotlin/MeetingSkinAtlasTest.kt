package com.titaniumPolitics.game

import com.badlogic.gdx.files.FileHandle
import com.badlogic.gdx.graphics.g2d.TextureAtlas.TextureAtlasData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import javax.imageio.ImageIO

class MeetingSkinAtlasTest {
    @Test
    fun meetingAndSpeechIconsAreRegisteredAndLightTextureExists() {
        val atlasFile = FileHandle(File("../assets/skin/titaniumSkin.atlas"))
        val atlas = TextureAtlasData(atlasFile, atlasFile.parent(), false)
        val names = atlas.regions.map { it.name }.toSet()
        assertTrue(
            names.containsAll(
                setOf("LightGrunge", "HelpGrunge", "HeartGrunge", "EnvelopeQuestionGrunge", "icon_activity_105")
            )
        )

        val light = atlas.regions.single { it.name == "LightGrunge" }
        val textureFile = light.page.textureFile.file()
        assertTrue(textureFile.isFile)
        val image = ImageIO.read(textureFile)
        assertEquals(64, image.width)
        assertEquals(64, image.height)
        assertEquals(64, light.width)
        assertEquals(64, light.height)
    }
}
