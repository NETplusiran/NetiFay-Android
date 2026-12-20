package com.v2ray.ang.root

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import org.junit.Assert.*
import org.junit.Test

class ProcessDeadlineTest {
    private class FakeProcess(blocked: Boolean) : Process() {
        private val done = CountDownLatch(if (blocked) 1 else 0)
        var destroyed = false
        override fun getOutputStream() = ByteArrayOutputStream()
        override fun getInputStream() = object : ByteArrayInputStream("ok".toByteArray()) {
            override fun read(bytes: ByteArray, off: Int, len: Int): Int {
                done.await()
                return super.read(bytes, off, len)
            }
        }
        override fun getErrorStream() = ByteArrayInputStream(byteArrayOf())
        override fun waitFor(): Int { done.await(); return 0 }
        override fun exitValue() = 0
        override fun destroy() { destroyed = true; done.countDown() }
    }

    @Test fun completedCommandReturnsOutput() {
        assertEquals(0 to "ok", FakeProcess(false).awaitOutput(5))
    }

    @Test(timeout = 5000) fun blockedPipeCannotPreventTimeout() {
        val process = FakeProcess(true)
        assertNull(process.awaitOutput(1))
        assertTrue(process.destroyed)
    }
}
