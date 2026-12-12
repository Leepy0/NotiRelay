package io.github.leepy0.notirelay.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 금액·시각 처리 공통 함수 */
object Amounts {
    /** "1,400원", "18500원" 같은 금액 표기 */
    private val AMOUNT = Regex("""(\d{1,3}(?:,\d{3})+|\d+)\s?원""")

    /** 본문에 금액 표기가 있는지 */
    fun hasAmount(text: String): Boolean = AMOUNT.containsMatchIn(text)

    /** 본문에서 처음 나오는 금액 (없으면 null) */
    fun first(text: String): Long? = AMOUNT.find(text)?.groupValues?.get(1)?.let(::parse)

    /** "잔액 12,345원"처럼 결제 뒤 남은 돈을 적은 부분 */
    private val BALANCE = Regex("""잔액\s*:?\s*(\d{1,3}(?:,\d{3})+|\d+)\s?원""")

    /** 잔액 표기를 뺀 문구 (결제 금액과 헷갈리지 않게) */
    fun withoutBalance(text: String): String = BALANCE.replace(text, " ")

    /** "4,594,483" → 4594483 */
    fun parse(digits: String): Long? = digits.replace(",", "").toLongOrNull()
}

object Times {
    val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

    fun atSeoul(epochMs: Long): OffsetDateTime = Instant.ofEpochMilli(epochMs).atZone(SEOUL).toOffsetDateTime()

    /** 2026-12-11T19:38:00+09:00 형식 */
    fun iso(epochMs: Long): String = ISO.format(atSeoul(epochMs))

    fun iso(local: LocalDateTime): String = ISO.format(local.atZone(SEOUL).toOffsetDateTime())

    /**
     * 본문의 월/일에 연도를 붙인다. 연도는 알림 수신 시각에서 가져오고,
     * 본문 날짜가 수신일보다 한 달 넘게 미래면 지난해로 본다 (12월 거래가 1월에 알림으로 올 때)
     */
    fun resolveDate(month: Int, day: Int, postTime: Long): LocalDate? {
        val posted = atSeoul(postTime).toLocalDate()
        val sameYear = runCatching { LocalDate.of(posted.year, month, day) }.getOrNull()
        if (sameYear != null && !sameYear.isAfter(posted.plusDays(31))) return sameYear
        return runCatching { LocalDate.of(posted.year - 1, month, day) }.getOrNull()
    }
}
