package com.titaniumPolitics.game.ui.widget

internal class SpeechSequence<T>(
    private val showLine: (T) -> Unit,
    private val hide: () -> Unit,
) {
    private val pending = ArrayDeque<T>()
    private var completion: ((Throwable?) -> Unit)? = null

    fun start(lines: List<T>, onFinished: (Throwable?) -> Unit) {
        cancel()
        completion = onFinished
        pending.addAll(lines)
        advance()
    }

    fun advance() {
        if (completion == null) return
        if (pending.isEmpty()) {
            cancel()
        } else {
            try {
                showLine(pending.removeFirst())
            } catch (e: Throwable) {
                cancel(e)
                throw e
            }
        }
    }

    fun cancel(error: Throwable? = null) {
        pending.clear()
        val callback = completion
        completion = null
        try {
            hide()
        } finally {
            callback?.invoke(error)
        }
    }
}
