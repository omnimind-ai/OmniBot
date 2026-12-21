package cn.com.omnimind.uikit.loader.cat

import kotlin.math.roundToInt

internal object PetPosition {
    // Reflect the overshoot once, losing most of the velocity at the edge.
    fun rebound(value: Float, limit: Int): Int {
        val max = limit.coerceAtLeast(0)
        val edge = value.coerceIn(0f, max.toFloat())
        return (edge - (value - edge) * 0.32f).roundToInt().coerceIn(0, max)
    }

    fun messageX(x: Int, size: Int, gap: Int, width: Int, screen: Int): Int {
        val left = x - gap - width
        val right = x + size + gap
        return (if (left >= 0 || x >= screen - x - size) left else right)
            .coerceIn(0, (screen - width).coerceAtLeast(0))
    }
}
