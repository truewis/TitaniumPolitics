package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.gameActions.Wait
import kotlinx.serialization.Serializable

@Serializable
class Event_ReservoirFirstVisit : EventObject("ReservoirFirstVisit", true) {
    override fun exec(a: Int, b: Int) {
        if (parent.player.place.name !in setOf("reservoirEast", "reservoirWest")) return
        onPlayDialogue("Reservoir")
        val marker = Information(
            author = parent.playerName,
            creationTime = parent.time,
            type = InformationType.ACTION,
            tgtTime = parent.time,
            tgtPlace = parent.player.place.name,
            tgtCharacter = parent.playerName,
            action = Wait(parent.playerName, parent.player.place.name),
            description = "ReservoirVisitMarker"
        )
        marker.knownTo += parent.playerName
        marker.rememberedBy += parent.playerName
        parent.addInformation(marker)
        deactivate()
    }
}
