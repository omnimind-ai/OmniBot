package cn.com.omnimind.bot.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ExponentialBackoffTest {
    @Test
    fun growsToTheCapAndRestartsAfterReset() {
        val backoff = ExponentialBackoff(initialMillis = 2, maxMillis = 9)
        assertEquals(listOf(2L, 4L, 8L, 9L, 9L), List(5) { backoff.next() })
        backoff.reset()
        assertEquals(2L, backoff.next())
    }
}
