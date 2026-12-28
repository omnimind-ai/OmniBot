package cn.com.omnimind.bot.util

/** Doubles from [initialMillis] to [maxMillis]. Owned by one loop; not thread-safe. */
internal class ExponentialBackoff(
    private val initialMillis: Long,
    private val maxMillis: Long,
) {
    private var upcoming = initialMillis

    fun next(): Long = upcoming.also { upcoming = (it * 2).coerceAtMost(maxMillis) }

    fun reset() {
        upcoming = initialMillis
    }
}
