package com.nkdraw.overlay

import android.content.Context
import android.graphics.drawable.GradientDrawable

object Neon {
    const val BG = 0xFF080A12.toInt()
    const val PANEL = 0xF2101522.toInt()
    const val CHIP = 0xFF1A2133.toInt()
    const val CYAN = 0xFF00E5FF.toInt()
    const val PURPLE = 0xFF9B5CFF.toInt()
    const val GREEN = 0xFF39FF88.toInt()
    const val GOLD = 0xFFFFD54F.toInt()
    const val ROSE = 0xFFFF4D7D.toInt()
    const val TEXT = 0xFFF4F7FF.toInt()
    const val MUTED = 0xFF8994AA.toInt()
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Context.rounded(fill: Int, radius: Int, stroke: Int = 0, strokeDp: Int = 1): GradientDrawable {
    val shape = GradientDrawable()
    shape.setColor(fill)
    shape.cornerRadius = dp(radius).toFloat()
    if (stroke != 0) shape.setStroke(dp(strokeDp), stroke)
    return shape
}
