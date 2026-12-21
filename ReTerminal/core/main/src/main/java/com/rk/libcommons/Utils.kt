package com.rk.libcommons

import android.content.Context
import kotlin.math.roundToInt

fun dpToPx(dp: Float, ctx: Context): Int = (dp * ctx.resources.displayMetrics.density).roundToInt()
