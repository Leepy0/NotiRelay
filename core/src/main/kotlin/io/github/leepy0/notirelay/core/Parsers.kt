package io.github.leepy0.notirelay.core

/** 출처별 파서. 형식을 모르면 null을 돌려주고, 호출한 쪽이 unknown으로 저장한다 */
fun interface Parser {
    fun parse(n: Incoming, src: String): PaymentRecord?
}

object Parsers {
    private val bySrc: Map<String, Parser> = mapOf(
        DefaultTargets.SRC_SAMSUNGCARD to SamsungCardParser,
    )

    /** 알림을 결제 기록으로 바꾼다. 맞는 파서가 없거나 형식이 다르면 원문을 담은 unknown 기록 */
    fun toRecord(n: Incoming, src: String): PaymentRecord =
        runCatching { bySrc[src]?.parse(n, src) }.getOrNull() ?: unknown(n, src)

    fun unknown(n: Incoming, src: String): PaymentRecord = PaymentRecord(
        src = src,
        type = RecordType.UNKNOWN,
        amount = Amounts.first(n.text),
        at = Times.iso(n.postTime),
        raw = n.text,
    )
}
