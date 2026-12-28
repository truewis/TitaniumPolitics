package com.titaniumPolitics.game.ui.meeting

import com.titaniumPolitics.game.core.MeetingAgenda
import java.util.IdentityHashMap
import kotlin.math.abs

private val bounceKeyframes = floatArrayOf(0f, 1.2f, 0.9f, 1.07f, 0.96f, 1.025f, 0.985f, 1.008f, 1f)

internal fun segmentBounceScale(age: Float): Float {
    val position = (age / MeetingBarAnimations.BOUNCE_DURATION * (bounceKeyframes.size - 1))
        .coerceIn(0f, (bounceKeyframes.size - 1).toFloat())
    val index = position.toInt()
    if (index == bounceKeyframes.lastIndex) return 1f
    val fraction = position - index
    return bounceKeyframes[index] + (bounceKeyframes[index + 1] - bounceKeyframes[index]) * fraction
}

internal class MeetingBarAnimations {
    private data class Transition(
        val target: Int, val infoKey: String?, val infoTarget: Int?, var settleSteps: Long = 2
    )
    private data class Track(
        var value: Int, val pending: ArrayDeque<Transition>, var elapsed: Float = 0f,
        val pulses: MutableMap<Int, Float> = hashMapOf()
    )

    private val tracks = IdentityHashMap<MeetingAgenda, Track>()
    private val infoValues = hashMapOf<String, Int>()
    private val infoPulses = hashMapOf<String, MutableMap<Int, Float>>()

    val activeAgendas: List<MeetingAgenda> get() = tracks.keys.toList()
    fun agendaValue(agenda: MeetingAgenda): Int? = tracks[agenda]?.value
    fun infoValue(key: String): Int? = infoValues[key]
    fun agendaScales(agenda: MeetingAgenda): Map<Int, Float> = scales(tracks[agenda]?.pulses)
    fun infoScales(key: String): Map<Int, Float> = scales(infoPulses[key])

    fun enqueue(agenda: MeetingAgenda, previous: Int, target: Int, infoKey: String?, infoTarget: Int?) {
        val track = tracks.getOrPut(agenda) { Track(previous, ArrayDeque()) }
        track.pending.addLast(Transition(target, infoKey, infoTarget))
        if (infoKey != null && infoTarget != null) {
            infoValues[infoKey] = 0
            infoPulses[infoKey] = hashMapOf()
        }
    }

    fun advance(delta: Float): List<MeetingAgenda> {
        val completed = arrayListOf<MeetingAgenda>()
        infoPulses.values.forEach { agePulses(it, delta) }
        val iterator = tracks.entries.iterator()
        while (iterator.hasNext()) {
            val (agenda, track) = iterator.next()
            agePulses(track.pulses, delta)
            track.elapsed += delta.coerceAtLeast(0f)
            var steps = (track.elapsed / STEP_SECONDS).toLong()
            if (steps == 0L) continue
            track.elapsed -= steps * STEP_SECONDS
            while (steps > 0 && track.pending.isNotEmpty()) {
                val transition = track.pending.first()
                val infoCurrent = transition.infoKey?.let(infoValues::get)
                val remaining = maxOf(
                    abs(transition.target.toLong() - track.value),
                    if (infoCurrent != null && transition.infoTarget != null)
                        abs(transition.infoTarget.toLong() - infoCurrent) else 0L
                )
                if (remaining == 0L) {
                    val held = minOf(steps, transition.settleSteps)
                    steps -= held
                    transition.settleSteps -= held
                    if (transition.settleSteps == 0L) {
                        transition.infoKey?.let {
                            infoValues.remove(it)
                            infoPulses.remove(it)
                        }
                        track.pending.removeFirst()
                    }
                    continue
                }
                val consumed = minOf(steps, remaining)
                recordPulses(track.pulses, track.value, transition.target, consumed, steps, track.elapsed)
                track.value = toward(track.value, transition.target, consumed)
                if (infoCurrent != null && transition.infoKey != null && transition.infoTarget != null) {
                    infoPulses[transition.infoKey]?.let {
                        recordPulses(it, infoCurrent, transition.infoTarget, consumed, steps, track.elapsed)
                    }
                    infoValues[transition.infoKey] = toward(infoCurrent, transition.infoTarget, consumed)
                }
                steps -= consumed
            }
            if (track.pending.isEmpty()) {
                iterator.remove()
                completed.add(agenda)
            }
        }
        return completed
    }

    fun clear() {
        tracks.clear()
        infoValues.clear()
        infoPulses.clear()
    }

    private fun agePulses(pulses: MutableMap<Int, Float>, delta: Float) {
        val iterator = pulses.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val age = entry.value + delta.coerceAtLeast(0f)
            if (age >= BOUNCE_DURATION) iterator.remove() else entry.setValue(age)
        }
    }

    private fun recordPulses(
        pulses: MutableMap<Int, Float>, current: Int, target: Int, consumed: Long, steps: Long, remainder: Float
    ) {
        for (index in maxOf(1L, consumed - 2)..consumed) {
            val previous = toward(current, target, index - 1)
            val value = toward(current, target, index)
            val age = remainder + (steps - index) * STEP_SECONDS
            if (age < BOUNCE_DURATION && abs(value.toLong()) > abs(previous.toLong())) pulses[value] = age
        }
    }

    private fun scales(pulses: Map<Int, Float>?): Map<Int, Float> =
        pulses?.mapValues { segmentBounceScale(it.value) } ?: emptyMap()

    private fun toward(current: Int, target: Int, steps: Long): Int =
        if (target >= current) (current.toLong() + steps).coerceAtMost(target.toLong()).toInt()
        else (current.toLong() - steps).coerceAtLeast(target.toLong()).toInt()

    companion object {
        const val STEP_SECONDS = 0.32f
        const val BOUNCE_DURATION = STEP_SECONDS * 2f
    }
}
