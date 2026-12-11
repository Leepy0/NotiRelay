package io.github.leepy0.notirelay.ui

import io.github.leepy0.notirelay.core.Target
import io.github.leepy0.notirelay.core.Times
import java.text.NumberFormat
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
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

private val DAY_LABEL = DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN)
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_CLOCK = DateTimeFormatter.ofPattern("MM/dd HH:mm")

/** 2026-12-11 → "12월 11일 (금)" */
fun dayLabel(day: LocalDate): String = DAY_LABEL.format(day)

/** 기록의 at 값(ISO-8601)에서 시:분만. 형식이 다르면 수신 시각을 쓴다 */
fun clockOf(iso: String, fallbackMs: Long): String =
    runCatching { CLOCK.format(OffsetDateTime.parse(iso)) }.getOrElse { CLOCK.format(Times.atSeoul(fallbackMs)) }

/** 수신 시각을 "12/11 19:38"로 */
fun dayClock(epochMs: Long): String = DAY_CLOCK.format(Times.atSeoul(epochMs))

/** 기록의 src 값이나 패키지 이름을 화면에 보일 이름으로 바꾸는 표 (수집 대상 목록에서 만든다) */
fun sourceLabels(targets: List<Target>): Map<String, String> = buildMap {
    targets.forEach { t ->
        put(t.key, t.label)
        put(t.srcValue, t.label)
    }
}
