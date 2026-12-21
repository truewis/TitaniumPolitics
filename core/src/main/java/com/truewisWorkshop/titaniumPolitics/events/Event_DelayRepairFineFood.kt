package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.Quest
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_DelayRepairFineFood(
    val targetApparatusID: String,
    val hospitalApparatusID: String,
    val repairSearchFrom: Int,
) : EventObject(ReadOnly.questProp("DelayRepairFineFood-name"), true), IQuestEventObject {

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("DelayRepairFineFood-title"),
        ReadOnly.questProp("DelayRepairFineFood-desc"),
        tgtPlace = "fineFoodStore-1",
    )

    override fun exec(a: Int, b: Int) {
        val foodAtHome = parent.places["home_Rui"]?.resources?.get("fineFood") ?: 0.0
        if (foodAtHome < 1.0) return

        parent.eventSystem.add(
            Event_DelayRepairBribeAgros(
                targetApparatusID = targetApparatusID,
                hospitalApparatusID = hospitalApparatusID,
                repairSearchFrom = repairSearchFrom,
                searchFrom = parent.time,
            )
        )
        deactivate()
    }
}
