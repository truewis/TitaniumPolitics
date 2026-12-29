package com.titaniumPolitics.game.ui

import com.titaniumPolitics.game.core.ReactionKind

internal data class PlayerStatusChange(val kind: ReactionKind, val delta: Int)

internal class PlayerStatusChanges(health: Double, will: Double) {
    private var health = health.toInt()
    private var will = will.toInt()
    private val pending = ArrayDeque<PlayerStatusChange>()

    fun update(health: Double, will: Double) {
        val newHealth = health.toInt()
        val newWill = will.toInt()
        enqueue(ReactionKind.HEALTH, newHealth - this.health)
        enqueue(ReactionKind.WILL, newWill - this.will)
        this.health = newHealth
        this.will = newWill
    }

    private fun enqueue(kind: ReactionKind, delta: Int) {
        if (delta == 0) return
        val last = pending.lastOrNull()
        if (last == null || last.kind != kind || (last.delta > 0) != (delta > 0)) {
            pending.addLast(PlayerStatusChange(kind, delta))
        } else {
            pending.removeLast()
            pending.addLast(PlayerStatusChange(kind, last.delta + delta))
        }
    }

    fun next(): PlayerStatusChange? = pending.removeFirstOrNull()
    fun clear() = pending.clear()
}
