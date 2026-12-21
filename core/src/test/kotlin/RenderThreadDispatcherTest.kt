package com.titaniumPolitics.game.ui

import com.badlogic.gdx.utils.GdxRuntimeException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class RenderThreadDispatcherTest {
    @Test
    fun runsInlineOnTheRenderThread() {
        val dispatcher = RenderThreadDispatcher { error("Should not post") }
        assertSame(Thread.currentThread(), dispatcher.execute("testing") { Thread.currentThread() })
    }

    @Test
    fun dispatchesWorkerRequestsAndPropagatesFailures() {
        val queue = LinkedBlockingQueue<Runnable>()
        val dispatcher = RenderThreadDispatcher { queue.add(it) }
        val worker = Executors.newSingleThreadExecutor()
        try {
            val result = worker.submit<Thread> { dispatcher.execute("testing") { Thread.currentThread() } }
            val task = queue.poll(5, TimeUnit.SECONDS)
            assertTrue(task != null)
            task!!.run()
            assertSame(Thread.currentThread(), result.get(5, TimeUnit.SECONDS))

            val failure = IllegalStateException("load failed")
            val failedResult = worker.submit<Unit> { dispatcher.execute("testing") { throw failure } }
            val failedTask = queue.poll(5, TimeUnit.SECONDS)
            assertTrue(failedTask != null)
            failedTask!!.run()
            val error = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException::class.java) {
                failedResult.get(5, TimeUnit.SECONDS)
            }
            assertTrue(error.cause is GdxRuntimeException)
            assertSame(failure, error.cause!!.cause)
            assertEquals("Failed while testing", error.cause!!.message)
        } finally {
            worker.shutdownNow()
        }
    }
}
