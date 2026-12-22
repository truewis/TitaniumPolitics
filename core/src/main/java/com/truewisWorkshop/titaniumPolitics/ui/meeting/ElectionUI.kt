package com.titaniumPolitics.game.ui.meeting

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.Group
import com.badlogic.gdx.scenes.scene2d.ui.Table
import com.titaniumPolitics.game.core.GameState
import com.titaniumPolitics.game.core.Party
import com.titaniumPolitics.game.ui.widget.VoteSupportBarUI

internal fun layoutElectionBars(table: Table, bars: List<Actor>) {
    bars.forEach { bar ->
        table.add(bar).size(300f, 90f).pad(8f)
        table.row()
    }
}

class ElectionUI(val gameState: GameState, val party: Party, val candidates: Set<String>) : Table() {
    val voteBars = candidates.sorted().map(::VoteSupportBarUI)

    val refresh: (GameState) -> Unit = {
        Gdx.app.postRunnable {
            if (parent != null) refresh()
        }
    }

    init {
        layoutElectionBars(this, voteBars)
        gameState.updateUI += refresh
        refresh()
    }

    fun refresh() {
        val support = if (candidates.isEmpty()) emptyMap() else party.getVotes(candidates)
        val totalVotes = party.totalVotes.toFloat()
        voteBars.forEach { bar ->
            val votes = support[bar.candidateName]?.toFloat() ?: 0f
            bar.setValue(if (totalVotes > 0) votes / totalVotes else 0f)
        }
    }

    override fun setParent(parent: Group?) {
        if (parent == null) gameState.updateUI -= refresh
        super.setParent(parent)
    }
}
