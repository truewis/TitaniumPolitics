package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.ReadOnly
import kotlinx.serialization.Serializable

@Serializable
class Event_KrailinHobby1 : EventObject(ReadOnly.questProp("KrailinHobby1-name"), true) {
    private fun hasReservoirAndSalvorPrerequisites(): Boolean {
        val reservoirMarker = parent.informations.values.firstOrNull {
            it.type == InformationType.ACTION && it.description == "ReservoirVisitMarker"
        } ?: return false
        val salvorMarker = parent.informations.values.firstOrNull {
            it.type == InformationType.ACTION && it.description == "Salvor1CompletedMarker"
        } ?: return false
        val afterTime = maxOf(reservoirMarker.creationTime, salvorMarker.creationTime) + ReadOnly.constInt("lengthOfDay")
        return parent.time >= afterTime
    }

    override fun exec(a: Int, b: Int) {
        if (hasReservoirAndSalvorPrerequisites() &&
            parent.player.place.name == "reservoirWest" && parent.player.currentMeeting?.currentCharacters?.containsAll(
                listOf("Krailin", "Rui")
            )
            ?: false
        ) {
            onPlayDialogue("KrailinHobby1")
            parent.eventSystem.add(Event_KrailinHobby2())
            deactivate()
        }
    }

}
