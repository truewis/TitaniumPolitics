package com.titaniumPolitics.game.events

import kotlinx.serialization.Serializable

@Serializable
class Event_Dilemma2 : EventObject("Dilemma2", true) {
    override fun exec(a: Int, b: Int) {
        val place = parent.player.place.name
        if (!parent.places[place]!!.isAccidentScene) return
        if (parent.player.currentMeeting?.currentCharacters?.contains("DrHess") != true) return
        onPlayDialogue("Dilemma2")
        deactivate()
    }
}
