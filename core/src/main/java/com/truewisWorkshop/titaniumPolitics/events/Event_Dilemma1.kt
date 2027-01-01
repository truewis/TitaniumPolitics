package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.InformationType
import kotlinx.serialization.Serializable

@Serializable
class Event_Dilemma1 : EventObject("Dilemma1", true) {
    override fun exec(a: Int, b: Int) {
        val place = parent.player.place.name
        if (!parent.places[place]!!.isAccidentScene) return
        if (parent.player.currentMeeting?.currentCharacters?.contains("Salvor") != true) return
        val fireAccidentKnown = parent.informations.values.any { info ->
            parent.playerName in info.knownTo &&
                info.type == InformationType.ACCIDENT &&
                info.tgtPlace == place &&
                info.description?.equals("FIRE", ignoreCase = true) == true
        }
        if (!fireAccidentKnown) return
        onPlayDialogue("Dilemma1")
        deactivate()
    }
}
