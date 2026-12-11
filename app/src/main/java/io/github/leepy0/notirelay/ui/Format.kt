package io.github.leepy0.notirelay.ui

import java.text.NumberFormat
import java.util.Locale

/** "3분 전" 같은 상대 시각. 0이면 기록이 없다는 뜻 */
fun ago(thenMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (thenMs <= 0) return "기록 없음"
    val min = ((nowMs - thenMs) / 60_000).coerceAtLeast(0)
    return when {
        min < 1 -> "방금"
        min < 60 -> "${min}분 전"
        min < 60 * 24 -> "${min / 60}시간 전"
        else -> "${min / (60 * 24)}일 전"
    }
}

private val WON = NumberFormat.getIntegerInstance(Locale.KOREA)

/** 1400 → "1,400원" */
fun won(amount: Long): String = "${WON.format(amount)}원"
