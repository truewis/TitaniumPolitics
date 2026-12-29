package com.titaniumPolitics.game.events

import kotlinx.serialization.Serializable

@Serializable
class Event_PrologueYuhoaArrest(val requestName: String) : EventObject("PrologueYuhoaArrest", true) {
    override fun exec(a: Int, b: Int) {
        val request = parent.requests[requestName]
        if (request?.completed == true) {
            onPlayDialogue("Prologue1")
            parent.eventSystem.add(Event_PrologueAlinaAccident2())
            deactivate()
            return
        }
        if (request == null) {
            deactivate(false)
        }
    }
}
