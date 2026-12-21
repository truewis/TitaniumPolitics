package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.InformationType
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.core.gameActions.UnofficialResourceTransfer
import com.titaniumPolitics.game.ui.Quest
import com.titaniumPolitics.game.ui.widget.SpeechUI
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_DelayRepairBribeAgros(
    val targetApparatusID: String,
    val hospitalApparatusID: String,
    val repairSearchFrom: Int,
    val searchFrom: Int,
) : EventObject(ReadOnly.questProp("DelayRepairBribeAgros-name"), true), IQuestEventObject {

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("DelayRepairBribeAgros-title"),
        ReadOnly.questProp("DelayRepairBribeAgros-desc"),
        tgtPlace = "home_Agros",
        tgtCharacters = listOf("Agros"),
    )

    private fun hasBribeTransfer(): Boolean = parent.informations.values.any { info ->
        val transfer = info.action as? UnofficialResourceTransfer
        info.creationTime > searchFrom &&
            info.type == InformationType.ACTION &&
            transfer?.let {
                it.sbjCharacter == parent.playerName &&
                    it.toWhere == "home_Agros" &&
                    it.resources["fineFood"] >= 1.0
            } == true
    }

    override fun exec(a: Int, b: Int) {
        if (!hasBribeTransfer()) return

        onPlayDialogue("DelayRepairBribeAgros")
        parent.eventSystem.add(
            Event_DelayRepair4(
                targetApparatusID = targetApparatusID,
                hospitalApparatusID = hospitalApparatusID,
                searchFrom = repairSearchFrom,
            )
        )
        deactivate()
    }

    override fun displayEmoji(who: String): SpeechUI.EmojiType =
        if (who == "Agros") SpeechUI.EmojiType.TALK else SpeechUI.EmojiType.NONE
}
