package com.titaniumPolitics.game.ui

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.utils.GdxRuntimeException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

internal class RenderThreadDispatcher(
    private val post: (Runnable) -> Unit = { Gdx.app.postRunnable(it) }
) {
    private val renderThread = Thread.currentThread()

    fun <T> execute(description: String, action: () -> T): T {
        if (Thread.currentThread() === renderThread) return action()

        val task = FutureTask(action)
        post(task)
        try {
            return task.get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw GdxRuntimeException("Interrupted while $description", e)
        } catch (e: ExecutionException) {
            throw GdxRuntimeException("Failed while $description", e.cause)
        }
    }
}
