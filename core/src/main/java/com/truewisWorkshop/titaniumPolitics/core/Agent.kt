package com.titaniumPolitics.game.core

import com.titaniumPolitics.game.core.NPCRoutines.IMeetingRoutine
import com.titaniumPolitics.game.core.NPCRoutines.MeetingRoutine
import com.titaniumPolitics.game.core.NPCRoutines.Routine
import com.titaniumPolitics.game.core.gameActions.EndSpeech
import com.titaniumPolitics.game.core.gameActions.EndMeeting
import com.titaniumPolitics.game.core.gameActions.GameAction
import com.titaniumPolitics.game.core.gameActions.LeaveMeeting
import com.titaniumPolitics.game.core.gameActions.Wait
import kotlinx.serialization.Serializable

@Serializable
sealed class Agent : GameStateElement() {
    private var _name: String? = null
    override val name: String
        get() = _name ?: parent.nonPlayerAgents.filter { it.value == this }.keys.first().also { _name = it }
    val character: Character
        get() = parent.characters[name]!!
    val place
        get() = parent.places.values.find { it.characters.contains(name) }!!.name

    open fun chooseAction(): GameAction {
        return Wait(character.name, place)
    }

    //Any action that has to be executed before executing the current routine.
    fun blockExecution(routines: List<Routine>): GameAction? {
        //Leave meeting or conference if the routine was changed.
        //This allows the character to leave the meeting if it has a higher priority routine.
        if (routines.isEmpty()) return null
        val currentMeeting = character.currentMeeting
        if (currentMeeting != null && routines.none {
                it is MeetingRoutine && it.meetingName == parent.meetingName(currentMeeting)
            }) {
            LeaveMeeting(name, place, parent).also {
                if (it.isValid()) return it
            }
            //If leaving meeting is not possible, try ending speech.
            val nextSpeaker = currentMeeting.currentCharacters.firstOrNull { it != name }
            if (nextSpeaker != null) {
                EndSpeech(name, place, nextSpeaker, parent).also {
                    if (it.isValid()) return it
                }
            }

            return meetingSafeFallback()
        }
        return null
    }

    internal fun meetingSafeFallback(): GameAction {
        val meeting = character.currentMeeting
        if (meeting?.currentSpeaker == name) {
            val nextSpeaker = meeting.currentCharacters.firstOrNull { it != name }
            if (nextSpeaker != null) return EndSpeech(name, place, nextSpeaker, parent)
            val endMeeting = EndMeeting(name, place, parent)
            check(endMeeting.isValid()) {
                "Speaker $name has no other participant to hand off to and cannot end ${meeting.type}."
            }
            return endMeeting
        }
        return Wait(name, place)
    }

    open fun printStatus(): String {
        return ("Agent $name at $place")
    }

}
