package com.timcordova.quartzlore.ui

import kotlin.math.roundToLong

object Format {
    /** 18:19, or 1:02:03 past an hour. */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** 3m 45s, or 2h 10m. */
    fun short(ms: Long): String {
        val total = ms.coerceAtLeast(0) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${s}s"
            else -> "${s}s"
        }
    }

    /** 46m 46s left (1.5x): the real time left at the current speed. */
    fun left(remainingMs: Long, speed: Float): String {
        val real = (remainingMs / speed.coerceAtLeast(0.1f)).roundToLong()
        val label = short(real) + " left"
        return if (speed != 1f) "$label (${speed(speed)})" else label
    }

    /** 13 hrs and 31 mins */
    fun length(ms: Long): String {
        val totalMin = ms / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        val hrs = if (h == 1L) "hr" else "hrs"
        val mins = if (m == 1L) "min" else "mins"
        return when {
            h > 0 && m > 0 -> "$h $hrs and $m $mins"
            h > 0 -> "$h $hrs"
            else -> "$m $mins"
        }
    }

    /** 1x, 1.5x, 1.25x */
    fun speed(value: Float): String {
        val rounded = Math.round(value * 100f) / 100f
        val text = if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString().trimEnd('0').trimEnd('.')
        return "${text}x"
    }
}
