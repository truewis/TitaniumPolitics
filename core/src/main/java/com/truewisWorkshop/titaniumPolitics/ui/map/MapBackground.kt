package com.titaniumPolitics.game.ui.map

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.titaniumPolitics.game.core.GameState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Procedurally generated map background. It tiles grayscale SVG brushes (assets/map/brushes) along the station
 * structure derived from place coordinates and apparatuses: station barriers, mineshafts, and water / electric grids.
 * Pieces fade out with distance from the places known to the player, into a solid gray backdrop.
 */
class MapBackground(private val gameState: GameState, private val owner: MapUI) : Actor() {
    private class Piece(
        val region: TextureRegion, val x: Float, val y: Float, val w: Float, val h: Float,
        val angle: Float, val alpha: Float
    )

    private val pieces = ArrayList<Piece>()
    private val whitePixel = ktx.scene2d.Scene2DSkin.defaultSkin.getRegion("white-pixel")
    private var known: List<Pair<Float, Float>> = emptyList()

    init {
        touchable = Touchable.disabled
    }

    override fun draw(batch: Batch, parentAlpha: Float) {
        batch.setColor(BACKDROP.r, BACKDROP.g, BACKDROP.b, parentAlpha)
        batch.draw(whitePixel, x, y, width, height)
        pieces.forEach {
            batch.setColor(1f, 1f, 1f, it.alpha * parentAlpha)
            batch.draw(it.region, x + it.x, y + it.y - it.h / 2, 0f, it.h / 2, it.w, it.h, 1f, 1f, it.angle)
        }
        batch.setColor(Color.WHITE)
    }

    fun rebuild(knownPlaces: Collection<String>) {
        pieces.clear()
        setBounds(0f, 0f, owner.dataTable.width, owner.dataTable.height)
        known = knownPlaces.mapNotNull { gameState.places[it]?.coordinates }.map { it.x.toFloat() to it.z.toFloat() }
        if (known.isEmpty()) return
        buildShafts()
        buildPipes()
        buildBarriers()
    }

    private fun station() = gameState.places.values.filter {
        it.isBuildingIn == null && !it.name.startsWith("mine") && !it.name.startsWith("home_") &&
                !it.name.contains("corridor") && it.name != "theEngine"
    }

    private fun point(name: String): Pair<Float, Float>? =
        gameState.places[name]?.coordinates?.let { it.x.toFloat() to it.z.toFloat() }

    private fun buildBarriers() {
        val st = station()
        if (st.isEmpty()) return
        val half = st.maxOf { abs(it.coordinates.x.toFloat()) } + BARRIER_MARGIN
        val bottom = st.minOf { it.coordinates.z.toFloat() } - 1f

        fun line(prefix: String) = gameState.places.keys.filter { it.startsWith(prefix) }
            .mapNotNull { point(it) }.sortedBy { it.first }

        fun extended(pts: List<Pair<Float, Float>>) =
            if (pts.isEmpty()) pts else listOf(-half to pts.first().second) + pts + listOf(half to pts.last().second)

        val outer = extended(line("outerBarrier"))
        val middle = extended(line("securityCheck"))
        outer.zipWithNext().forEach { (a, b) -> strip(Brush.WALL_OUTER, a, b, 40f, 0f, 0f, 0.9f) }
        middle.zipWithNext().forEach { (a, b) -> strip(Brush.WALL_MIDDLE, a, b, 28f, 0f, 0f, 0.9f) }
        line("securityCheck").forEach { stamp(Brush.WALL_GATE, it, 56f, 0f, 0f, 1f) }
        if (outer.isNotEmpty()) {
            val top = outer.first().second to outer.last().second
            strip(Brush.WALL_MIDDLE, -half to top.first, -half to bottom, 28f, 0f, 0f, 0.9f)
            strip(Brush.WALL_MIDDLE, half to top.second, half to bottom, 28f, 0f, 0f, 0.9f)
        }
    }

    private fun buildShafts() {
        val verticals = Regex("^mineVertical([A-Z])(\\d+)$")
        gameState.places.keys.mapNotNull { verticals.matchEntire(it) }
            .groupBy { it.groupValues[1] }.forEach { (letter, matches) ->
                val levels = matches.map { it.groupValues[2].toInt() }.sorted()
                var prev = point("excavationShaft$letter")
                levels.forEach { level ->
                    val v = point("mineVertical$letter$level") ?: return@forEach
                    if (prev != null) strip(Brush.SHAFT, prev!!, v, 36f, 0f, 0f, 0.9f)
                    point("mineHorizontal$letter$level")?.let { strip(Brush.SHAFT, v, it, 28f, 0f, 0f, 0.8f) }
                    prev = v
                }
            }
    }

    private fun buildPipes() {
        // Apparatuses of buildings count for the node hosting them, which shares its coordinates.
        val water = LinkedHashSet<Pair<Float, Float>>()
        val electric = LinkedHashSet<Pair<Float, Float>>()
        gameState.places.values.filter { !it.name.startsWith("home_") && !it.name.contains("corridor") }.forEach { p ->
            val pt = p.coordinates.x.toFloat() to p.coordinates.z.toFloat()
            val names = p.apparatuses.map { it.name.lowercase() }
            if (names.any { "water" in it || "electrolysis" in it }) water.add(pt)
            if (names.any { "energy" in it || "reactor" in it || "cooler" in it }) electric.add(pt)
        }
        grid(water.toList(), Brush.PIPE_WATER, Brush.JUNCTION_WATER, 14f, 34f, -6f, true)
        grid(electric.toList(), Brush.PIPE_ELECTRIC, Brush.JUNCTION_ELECTRIC, 8f, 22f, 6f, false)
    }

    /** Connects the nodes with a minimum spanning tree, routed in right angles. */
    private fun grid(
        nodes: List<Pair<Float, Float>>, pipe: Brush, junction: Brush,
        thickness: Float, junctionSize: Float, offset: Float, horizontalFirst: Boolean
    ) {
        if (nodes.isEmpty()) return
        val inTree = mutableListOf(nodes[0])
        val rest = nodes.drop(1).toMutableList()
        while (rest.isNotEmpty()) {
            var best: Triple<Pair<Float, Float>, Pair<Float, Float>, Float>? = null
            for (a in inTree) for (b in rest) {
                val d = abs(a.first - b.first) + abs(a.second - b.second)
                if (best == null || d < best.third) best = Triple(a, b, d)
            }
            val (a, b, _) = best!!
            val corner = if (horizontalFirst) b.first to a.second else a.first to b.second
            strip(pipe, a, corner, thickness, offset, offset, 0.8f)
            strip(pipe, corner, b, thickness, offset, offset, 0.8f)
            inTree.add(b)
            rest.remove(b)
        }
        nodes.forEach { stamp(junction, it, junctionSize, offset, offset, 0.9f) }
    }

    /** Alpha factor from the distance (in map units) to the nearest known place. */
    private fun fade(mx: Float, mz: Float): Float {
        val d = known.minOf { hypot(it.first - mx, it.second - mz) }
        val t = ((d - FADE_START) / (FADE_END - FADE_START)).coerceIn(0f, 1f)
        return 1f - t * t * (3f - 2f * t)
    }

    private fun stamp(brush: Brush, at: Pair<Float, Float>, size: Float, ox: Float, oy: Float, opacity: Float) {
        val alpha = fade(at.first, at.second) * opacity * BRUSH_OPACITY
        if (alpha < MIN_ALPHA) return
        val s = owner.convertToScreenCoords(at.first, at.second)
        val region = TextureRegion(brush.texture)
        pieces.add(Piece(region, s.first + ox - size / 2, s.second + oy, size, size, 0f, alpha))
    }

    /** Tiles [brush] along the segment between two map points. [ox]/[oy] shift the strip in screen pixels. */
    private fun strip(
        brush: Brush, a: Pair<Float, Float>, b: Pair<Float, Float>,
        thickness: Float, ox: Float, oy: Float, opacity: Float
    ) {
        val sa = owner.convertToScreenCoords(a.first, a.second)
        val sb = owner.convertToScreenCoords(b.first, b.second)
        val length = hypot(sb.first - sa.first, sb.second - sa.second)
        if (length < 1f) return
        val angle = atan2(sb.second - sa.second, sb.first - sa.first)
        val tileLength = thickness * brush.aspect
        val count = ceil(length / tileLength).toInt()
        for (i in 0 until count) {
            val start = i * tileLength
            val end = min(length, start + tileLength)
            val mid = (start + end) / 2 / length
            val alpha = fade(a.first + (b.first - a.first) * mid, a.second + (b.second - a.second) * mid) *
                    opacity * BRUSH_OPACITY
            if (alpha < MIN_ALPHA) continue
            val region = TextureRegion(brush.texture)
            region.u2 = (end - start) / tileLength
            pieces.add(
                Piece(
                    region, sa.first + ox + cos(angle) * start, sa.second + oy + sin(angle) * start,
                    end - start, thickness, Math.toDegrees(angle.toDouble()).toFloat(), alpha
                )
            )
        }
    }

    enum class Brush(val path: String) {
        WALL_OUTER(MapArt.BRUSH_WALL_OUTER), WALL_MIDDLE(MapArt.BRUSH_WALL_MIDDLE), WALL_GATE(MapArt.BRUSH_WALL_GATE),
        SHAFT(MapArt.BRUSH_SHAFT), PIPE_WATER(MapArt.BRUSH_PIPE_WATER), PIPE_ELECTRIC(MapArt.BRUSH_PIPE_ELECTRIC),
        JUNCTION_WATER(MapArt.BRUSH_JUNCTION_WATER), JUNCTION_ELECTRIC(MapArt.BRUSH_JUNCTION_ELECTRIC);

        val texture by lazy { MapArt.texture(path) }

        /** Tile length divided by tile thickness. */
        val aspect get() = texture.width.toFloat() / texture.height
    }

    companion object {
        private val BACKDROP = Color(0.18f, 0.18f, 0.18f, 1f)
        private const val BRUSH_OPACITY = 0.3f
        private const val MIN_ALPHA = 0.01f
        private const val FADE_START = 3f
        private const val FADE_END = 16f
        private const val BARRIER_MARGIN = 2f
    }
}
