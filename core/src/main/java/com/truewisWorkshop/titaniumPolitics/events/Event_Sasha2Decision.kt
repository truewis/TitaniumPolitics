package com.titaniumPolitics.game.events

import com.titaniumPolitics.game.core.AgendaType
import com.titaniumPolitics.game.core.Meeting
import com.titaniumPolitics.game.core.ReadOnly
import com.titaniumPolitics.game.ui.Quest
import com.titaniumPolitics.game.ui.widget.SimpleTextTooltipUI
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
class Event_Sasha2Decision(
    val infoKey: String,
    val startedAt: Int
) : EventObject(ReadOnly.questProp("Sasha2Decision-name"), true), IQuestEventObject {

    @Transient
    override val quest = Quest(
        ReadOnly.questProp("Sasha2Decision-title"),
        ReadOnly.questProp("Sasha2Decision-desc"),
        tgtPlace = "outerBarrierEast",
        tgtCharacters = listOf("Sasha"),
        dueTime = startedAt + 48 * ReadOnly.IDTH,
        getTooltip = { SimpleTextTooltipUI("Use the Sasha disclosure info in a meeting agenda before the deadline.") }
    )

    override fun exec(a: Int, b: Int) {
        if (parent.time > startedAt + 48 * ReadOnly.IDTH) {
            deactivate(false)
            return
        }
        val currentMeeting = parent.player.currentMeeting ?: return
        if (parent.playerName !in currentMeeting.currentCharacters) return

        if (isCoverUpAgenda(currentMeeting)) {
            onPlayDialogue("Sasha2Coverup")
            parent.setMutuality("Sasha", parent.playerName, 10.0, "Sasha2Coverup")
            deactivate()
            return
        }

        if (isReportAgenda(currentMeeting)) {
            onPlayDialogue("Sasha2Report")
            parent.setMutuality("Sasha", parent.playerName, -15.0, "Sasha2Report")
            parent.parties["safety"]?.members?.forEach { member ->
                if (member != parent.playerName) {
                    parent.setMutuality(member, parent.playerName, 5.0, "Sasha2Report")
                }
            }
            deactivate()
        }
    }

    private fun isCoverUpAgenda(meeting: Meeting): Boolean =
        meeting.agendas.any { agenda ->
            agenda.author == parent.playerName &&
                agenda.type == AgendaType.PRAISE &&
                agenda.subjectParams["character"] == "Sasha" &&
                infoKey in agenda.informationKeys
        }

    private fun isReportAgenda(meeting: Meeting): Boolean {
        val safetyMembers = parent.parties["safety"]?.members ?: emptySet()
        val hasSafetyWitness = meeting.currentCharacters.any { it in safetyMembers && it != parent.playerName }
        if (!hasSafetyWitness) return false
        return meeting.agendas.any { agenda ->
            agenda.author == parent.playerName &&
                agenda.type == AgendaType.DENOUNCE &&
                agenda.subjectParams["character"] == "Sasha" &&
                infoKey in agenda.informationKeys
        }
    }
}
