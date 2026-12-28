package com.titaniumPolitics.game.ui

internal class NewQuestTracker {
    private val unseen = mutableSetOf<Any>()
    private var open = false

    @Synchronized
    fun added(key: Any) {
        if (!open) unseen.add(key)
    }

    @Synchronized
    fun select(key: Any) {
        unseen.remove(key)
    }

    @Synchronized
    fun isNew(key: Any): Boolean = key in unseen

    @Synchronized
    fun open() {
        open = true
    }

    @Synchronized
    fun close() {
        open = false
        unseen.clear()
    }
}
