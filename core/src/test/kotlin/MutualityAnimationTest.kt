package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.ui.Image
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class MutualityAnimationTest {
    @Test
    fun negativeLineHasFiveZigzagSegmentsAndRevealsFromTheSource() {
        val start = Vector2(0f, 0f)
        val end = Vector2(300f, 0f)
        val points = mutualityLinePoints(start, end, false, 1f)
        assertEquals(6, points.size)
        assertEquals(start, points.first())
        assertEquals(end, points.last())
        assertTrue(points[1].y > 0f && points[2].y < 0f && points[3].y > 0f && points[4].y < 0f)
        val partial = mutualityLinePoints(start, end, false, 0.3f)
        assertEquals(3, partial.size)
        assertEquals(90f, partial.last().x, 0.001f)
        assertTrue(mutualityLinePoints(start, end, false, 0f).isEmpty())
    }

    @Test
    fun positiveLineHasThreeSmoothCosineCyclesAndReachesBothCenters() {
        val points = mutualityLinePoints(Vector2(0f, 0f), Vector2(300f, 0f), true, 1f)
        assertEquals(61, points.size)
        for (index in listOf(0, 20, 40, 60)) assertEquals(0f, points[index].y, 0.001f)
        for (index in listOf(5, 25, 45)) assertEquals(30f, points[index].y, 0.001f)
        for (index in listOf(15, 35, 55)) assertEquals(-30f, points[index].y, 0.001f)
        assertEquals(300f, points.last().x, 0.001f)
    }

    @Test
    fun centersUseCurrentNestedPositionsRatherThanCreationTimeCoordinates() {
        val owner = Group().apply { setPosition(30f, 40f) }
        val column = Group().apply { setPosition(50f, 60f) }
        val portrait = Actor().apply { setPosition(10f, 20f); setSize(100f, 80f) }
        owner.addActor(column)
        column.addActor(portrait)
        assertEquals(Vector2(110f, 120f), mutualityCenter(owner, portrait, 50f, 40f))
        column.moveBy(20f, -10f)
        portrait.moveBy(5f, 15f)
        assertEquals(Vector2(135f, 125f), mutualityCenter(owner, portrait, 50f, 40f))
    }

    @Test
    fun untransformedParentOffsetsAreIncludedDuringDrawing() {
        val root = Group().apply { setTransform(false); setPosition(15f, 20f) }
        val owner = Group().apply { setTransform(false); setPosition(30f, 40f) }
        val portrait = Actor().apply { setPosition(10f, 20f); setSize(100f, 80f) }
        var drawnCenter = Vector2()
        val effect = object : Actor() {
            override fun draw(batch: Batch, parentAlpha: Float) {
                drawnCenter = mutualityCenter(owner, portrait, 50f, 40f).add(x, y)
            }
        }
        root.addActor(owner)
        owner.addActor(portrait)
        owner.addActor(effect)
        val batch = Proxy.newProxyInstance(Batch::class.java.classLoader, arrayOf(Batch::class.java)) { _, _, _ -> null } as Batch
        root.draw(batch, 1f)
        assertEquals(Vector2(105f, 120f), drawnCenter)
    }

    @Test
    fun knockbackReturnsAndNumbersAreRoundedWithoutSigns() {
        assertEquals(0f, mutualityKnockback(0f), 0.001f)
        assertEquals(24f, mutualityKnockback(0.1f), 0.001f)
        assertEquals(0f, mutualityKnockback(0.5f), 0.001f)
        assertEquals("2", mutualityNumber(-1.5f))
        assertEquals("2", mutualityNumber(1.5f))
        assertEquals("0", mutualityNumber(-0.2f))
    }

    @Test
    fun reactionFollowsReassignedPortraitAndRestoresItWhenFinishedOrCancelled() {
        val owner = Group()
        val first = Image()
        val second = Image()
        var target = first
        var completions = 0
        val effect = MutualityArrowUI(owner, { first }, { target }, -2f) { completions++ }
        owner.addActor(effect)
        effect.act(0.49f)
        assertTrue(first.isVisible)
        effect.act(0.02f)
        assertTrue(!first.isVisible)
        target = second
        effect.act(0.1f)
        assertTrue(first.isVisible)
        assertTrue(!second.isVisible)
        effect.act(0.4f)
        assertTrue(second.isVisible)
        assertEquals(1, completions)
        effect.finish()
        assertEquals(1, completions)

        effect.restart()
        owner.addActor(effect)
        effect.act(0.5f)
        assertTrue(!second.isVisible)
        effect.finish()
        assertTrue(second.isVisible)
        assertEquals(2, completions)

        val positive = MutualityArrowUI(owner, { first }, { second }, 2f) {}
        owner.addActor(positive)
        positive.act(0.5f)
        assertTrue(second.isVisible)
        positive.finish()
    }

    @Test
    fun statusReactionStartsImmediatelyWithoutAnArrow() {
        val owner = Group()
        val target = Image()
        var completions = 0
        val effect = MutualityArrowUI(owner, null, { target }, -3f) { completions++ }
        owner.addActor(effect)
        effect.act(0.01f)
        assertTrue(!target.isVisible)
        effect.act(0.49f)
        assertTrue(target.isVisible)
        assertEquals(1, completions)
    }
}
