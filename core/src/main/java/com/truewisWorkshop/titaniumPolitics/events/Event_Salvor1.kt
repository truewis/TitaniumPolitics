package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.Information
import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.gameActions.Wait
import kotlinx.serialization.Serializable

@Serializable
class Event_Salvor1 : EventObject(ReadOnly.questProp("Salvor1-name"), true) {

    override fun exec(a: Int, b: Int) {
        if (parent.player.currentMeeting?.currentCharacters == hashSetOf("Salvor", "Rui")) {
            onPlayDialogue("Salvor1")
            val marker = Information(
                author = "Salvor",
                creationTime = parent.time,
                type = InformationType.ACTION,
                tgtTime = parent.time,
                tgtPlace = parent.player.place.name,
                tgtCharacter = "Salvor",
                action = Wait("Salvor", parent.player.place.name),
                description = "Salvor1CompletedMarker"
            )
            marker.knownTo += parent.playerName
            marker.rememberedBy += parent.playerName
            parent.addInformation(marker)
            parent.eventSystem.add(Event_Salvor2())
            deactivate()
        }
    }

}
