package com.titaniumPolitics.game.ui.map

import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable
import com.titaniumPolitics.game.ui.CapsuleStage

/** CC0 (Kenney) map art. See assets/map/CREDITS.txt. */
object MapArt {
    const val CORRIDOR_ROAD = "map/connections/corridor_road.png"
    const val CORRIDOR_ROAD_HEIGHT = 56f // 52px road plus 2px transparent border top and bottom, so linear filtering fades the edges

    private val BUILDING_TYPES = listOf(
        "office", "residential", "factory", "utility", "warehouse", "commercial",
        "civic", "waterTank", "comms", "storage", "farm", "security"
    )

    private fun buildingPath(type: String) = "map/buildings/building_$type.png"

    const val BACK_ICON = "map/ui_back.png"

    /** Grayscale background brushes, rasterized from the SVG sources by tools/rasterize_brushes.py. */
    const val BRUSH_WALL_OUTER = "map/brushes/wall_outer.png"
    const val BRUSH_WALL_MIDDLE = "map/brushes/wall_middle.png"
    const val BRUSH_WALL_GATE = "map/brushes/wall_gate.png"
    const val BRUSH_SHAFT = "map/brushes/shaft_segment.png"
    const val BRUSH_PIPE_WATER = "map/brushes/pipe_water.png"
    const val BRUSH_PIPE_ELECTRIC = "map/brushes/pipe_electric.png"
    const val BRUSH_JUNCTION_WATER = "map/brushes/junction_water.png"
    const val BRUSH_JUNCTION_ELECTRIC = "map/brushes/junction_electric.png"
    private val BRUSHES = listOf(
        BRUSH_WALL_OUTER, BRUSH_WALL_MIDDLE, BRUSH_WALL_GATE, BRUSH_SHAFT,
        BRUSH_PIPE_WATER, BRUSH_PIPE_ELECTRIC, BRUSH_JUNCTION_WATER, BRUSH_JUNCTION_ELECTRIC
    )

    val allPaths: List<String> get() = BUILDING_TYPES.map { buildingPath(it) } + CORRIDOR_ROAD + BACK_ICON + BRUSHES

    /** Picks a building sprite type from the place name. */
    fun buildingType(place: String): String {
        val n = place.lowercase()
        return when {
            "headquarters" in n || n.startsWith("workplace_") -> "office"
            "shop" in n || "market" in n || "tavern" in n || "winery" in n || "brewery" in n -> "commercial"
            "farm" in n -> "farm"
            "reservoir" in n || "tank" in n || "electrolysis" in n -> "waterTank"
            "recycle" in n || "yard" in n || "engine" in n || "excavation" in n || "mine" in n -> "factory"
            "school" in n || "observatory" in n || "cemetery" in n -> "civic"
            "security" in n || "rescue" in n || "barrier" in n -> "security"
            "port" in n -> "warehouse"
            else -> "utility"
        }
    }

    fun texture(path: String): Texture = CapsuleStage.instance.assetManager.get(path, Texture::class.java)

    fun buildingDrawable(place: String) =
        TextureRegionDrawable(texture(buildingPath(buildingType(place))))
}
