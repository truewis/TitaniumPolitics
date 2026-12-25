package com.titaniumPolitics.game.ui.meeting

import com.titaniumPolitics.game.core.SpeechInterpreter

internal object ListenerColumnLayout {
    const val VIEWPORT_HEIGHT = 800f
    const val ROW_HEIGHT = 200f
    const val SPEECH_HEIGHT = 300f

    fun height(count: Int): Float = maxOf(VIEWPORT_HEIGHT, count * ROW_HEIGHT + SPEECH_HEIGHT - ROW_HEIGHT)

    fun portraitY(count: Int, index: Int): Float = height(count) - SPEECH_HEIGHT - index * ROW_HEIGHT
}

internal fun groupSpeechBySpeaker(lines: List<SpeechInterpreter.SpeechLine>): List<List<SpeechInterpreter.SpeechLine>> {
    val groups = mutableListOf<MutableList<SpeechInterpreter.SpeechLine>>()
    lines.forEach { line ->
        if (groups.isEmpty() || groups.last().last().speaker != line.speaker) {
            groups.add(mutableListOf())
        }

        groups.last().add(line)
    }
    return groups
}

internal fun <T> findSpeechTarget(
    character: String,
    currentSpeakerPortrait: T,
    otherPortraits: List<T>,
    characterOf: (T) -> String,
): T? {
    return if (characterOf(currentSpeakerPortrait) == character) currentSpeakerPortrait
    else otherPortraits.firstOrNull { characterOf(it) == character }
}
