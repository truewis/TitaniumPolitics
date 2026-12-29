package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.Touchable
import com.badlogic.gdx.scenes.scene2d.ui.Image
import com.badlogic.gdx.scenes.scene2d.ui.Label
import com.badlogic.gdx.utils.Align
import ktx.scene2d.Scene2DSkin.defaultSkin
import space.earlygrey.shapedrawer.ShapeDrawer
import kotlin.math.sin

internal class MutualityArrowUI(
    private val owner: Group,
    private val source: (() -> Image?)?,
    private val destination: () -> Image?,
    private val delta: Float,
    private val onFinished: (MutualityArrowUI) -> Unit
) : Actor() {
    private val positive = delta > 0f
    private val lineDuration = if (source == null) 0f else MUTUALITY_LINE_DURATION
    private val effectColor = if (positive) Color(0.2f, 1f, 0.3f, 1f) else Color(1f, 0.2f, 0.2f, 1f)
    private val number by lazy {
        Label(mutualityNumber(delta), defaultSkin, "docTitle").apply {
            setAlignment(Align.center)
            setFontScale(0.4f)
            setSize(150f, 70f)
        }
    }
    private val pixel by lazy { defaultSkin.getRegion("white-pixel") }
    private var drawer: ShapeDrawer? = null
    private var drawerBatch: Batch? = null
    private var flashShader: ShaderProgram? = null
    private var elapsed = 0f
    private var hiddenPortrait: Image? = null
    private var wasVisible = true
    private var finished = false

    init {
        touchable = Touchable.disabled
    }

    override fun act(delta: Float) {
        super.act(delta)
        elapsed += delta
        if (elapsed >= lineDuration + MUTUALITY_REACTION_DURATION) {
            finish()
        } else if (!positive && elapsed >= lineDuration) {
            val target = destination()
            if (target !== hiddenPortrait) {
                restorePortrait()
                if (target != null) {
                    wasVisible = target.isVisible
                    hiddenPortrait = target
                    target.isVisible = false
                }
            }
        }
    }

    override fun draw(batch: Batch, parentAlpha: Float) {
        val originalColor = batch.color.cpy()
        try {
            drawEffect(batch, parentAlpha)
        } catch (error: Throwable) {
            finish()
            throw error
        } finally {
            batch.color = originalColor
        }
    }

    private fun drawEffect(batch: Batch, parentAlpha: Float) {
        val to = destination() ?: return
        to.validate()
        val end = mutualityCenter(owner, to, to.imageX + to.imageWidth / 2f, to.imageY + to.imageHeight / 2f)
            .add(x, y)
        val from = source?.invoke()
        from?.validate()
        val start = from?.let {
            mutualityCenter(owner, it, it.imageX + it.imageWidth / 2f, it.imageY + it.imageHeight / 2f).add(x, y)
        } ?: Vector2(end.x, end.y - 100f)
        val reaction = (elapsed - lineDuration).coerceAtLeast(0f)
        val alpha = if (elapsed < lineDuration) 1f else 1f - reaction / MUTUALITY_REACTION_DURATION
        if (source != null && from != null) {
            val renderer = if (drawerBatch === batch) drawer!! else ShapeDrawer(batch, pixel).also {
                drawer = it
                drawerBatch = batch
            }
            val lineColor = Color(effectColor).apply { a *= alpha * parentAlpha * color.a }
            val points = mutualityLinePoints(start, end, positive, elapsed / lineDuration)
            points.zipWithNext().forEach { (a, b) -> renderer.line(a.x, a.y, b.x, b.y, lineColor, 4f) }
        }

        if (elapsed >= lineDuration) {
            val bottomLeft = mutualityCenter(owner, to, to.imageX, to.imageY).add(x, y)
            val topRight = mutualityCenter(owner, to, to.imageX + to.imageWidth, to.imageY + to.imageHeight).add(x, y)
            val width = topRight.x - bottomLeft.x
            val height = topRight.y - bottomLeft.y
            val displacement = Vector2()
            if (positive) {
                repeat(7) { index ->
                    val stripeWidth = width / 14f
                    val pulse = 0.45f + 0.25f * sin(reaction * 15f - index * 0.8f)
                    batch.setColor(effectColor.r, effectColor.g, effectColor.b, pulse * alpha * parentAlpha)
                    batch.draw(pixel, bottomLeft.x + width * (index + 0.5f) / 7f, bottomLeft.y, stripeWidth, height)
                }
            } else if (hiddenPortrait === to && wasVisible) {
                val direction = Vector2(end).sub(start)
                if (!direction.isZero) direction.nor()
                displacement.set(direction).scl(mutualityKnockback(reaction))
                val x = bottomLeft.x + displacement.x
                val y = bottomLeft.y + displacement.y
                batch.setColor(to.color.r, to.color.g, to.color.b, to.color.a * parentAlpha)
                to.drawable.draw(batch, x, y, width, height)
                if (reaction < 0.2f) {
                    val previousShader = batch.shader
                    try {
                        batch.shader = whiteFlashShader()
                        batch.setColor(1f, 1f, 1f, (1f - reaction / 0.2f) * to.color.a * parentAlpha)
                        to.drawable.draw(batch, x, y, width, height)
                    } finally {
                        batch.shader = previousShader
                    }
                }
            }
            number.color = Color(effectColor).apply { a = alpha }
            number.setPosition(
                end.x + displacement.x - number.width / 2f,
                end.y + displacement.y - number.height / 2f + reaction * 100f
            )
            number.draw(batch, parentAlpha)
        }
    }

    fun restart() {
        restorePortrait()
        elapsed = 0f
        finished = false
    }

    fun finish() {
        if (finished) return
        finished = true
        restorePortrait()
        flashShader?.dispose()
        flashShader = null
        remove()
        onFinished(this)
    }

    private fun restorePortrait() {
        hiddenPortrait?.isVisible = wasVisible
        hiddenPortrait = null
    }

    private fun whiteFlashShader(): ShaderProgram {
        flashShader?.let { return it }
        val shader = ShaderProgram(
            """
            attribute vec4 a_position;
            attribute vec4 a_color;
            attribute vec2 a_texCoord0;
            uniform mat4 u_projTrans;
            varying vec4 v_color;
            varying vec2 v_texCoords;
            void main() {
                v_color = a_color;
                v_texCoords = a_texCoord0;
                gl_Position = u_projTrans * a_position;
            }
            """.trimIndent(),
            """
            #ifdef GL_ES
            precision mediump float;
            #endif
            varying vec4 v_color;
            varying vec2 v_texCoords;
            uniform sampler2D u_texture;
            void main() {
                gl_FragColor = vec4(1.0, 1.0, 1.0, texture2D(u_texture, v_texCoords).a * v_color.a);
            }
            """.trimIndent()
        )
        if (!shader.isCompiled) {
            val log = shader.log
            shader.dispose()
            error("Could not compile mutuality flash shader: $log")
        }
        flashShader = shader
        return shader
    }
}
