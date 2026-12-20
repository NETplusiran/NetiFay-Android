package com.v2ray.ang.root

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Drain stdout concurrently. A subprocess can keep the pipe open even after su exits. */
internal fun Process.awaitOutput(seconds: Long): Pair<Int, String>? {
    val result = FutureTask {
        val output = inputStream.bufferedReader().use { it.readText() }
        waitFor() to output
    }
    Thread(result, "root-output").apply { isDaemon = true }.start()
    try {
        return result.get(seconds, TimeUnit.SECONDS)
    } catch (_: TimeoutException) {
        return null
    } finally {
        if (!result.isDone) {
            result.cancel(true)
            destroy()
        }
    }
}
