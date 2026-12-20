package io.github.leepy0.notirelay.core

/** 출처별 파서. 형식을 모르면 null을 돌려주고, 호출한 쪽이 unknown으로 저장한다 */
fun interface Parser {
    fun parse(n: Incoming, src: String): PaymentRecord?
}

object Parsers {
    /** 파서나 자동 분류를 고칠 때마다 올린다. 앱은 이 값이 바뀌면 저장된 unknown 기록을 다시 읽고 중복·분류를 다시 맞춘다 */
    const val VERSION = 6

    private val bySrc: Map<String, Parser> = mapOf(
        DefaultTargets.SRC_SAMSUNGCARD to SamsungCardParser,
        TossParser.PKG to TossParser,
        NaverPayAppParser.PKG to NaverPayAppParser,
        NaverAppParser.PKG to NaverAppParser,
        TossBankKakaoParser.SENDER to TossBankKakaoParser,
    )

    /** 출처 이름이 기기마다 다른 문자 알림: 본문으로 알아보는 파서 */
    private val byContent: List<Parser> = listOf(MgBankParser)

    /** 알림을 결제 기록으로 바꾼다. 맞는 파서가 없거나 형식이 다르면 원문을 담은 unknown 기록 */
    fun toRecord(n: Incoming, src: String): PaymentRecord =
        runCatching { bySrc[src]?.parse(n, src) }.getOrNull()
            ?: byContent.firstNotNullOfOrNull { p -> runCatching { p.parse(n, src) }.getOrNull() }
            ?: unknown(n, src)

    /**
     * 형식을 모르는 알림. 나중에 파서를 만들 수 있게 제목도 원문에 붙인다 (앱 알림은 금액이 제목에 오기도 함).
     * 금액은 잔액 표기를 빼고 본문, 없으면 제목에서 찾는다
     */
    fun unknown(n: Incoming, src: String): PaymentRecord {
        val title = n.title.trim()
        val withTitle = title.isNotEmpty() && !n.text.contains(title)
        return PaymentRecord(
            src = src,
            type = RecordType.UNKNOWN,
            amount = Amounts.first(Amounts.withoutBalance(n.text)) ?: Amounts.first(Amounts.withoutBalance(title)),
            at = Times.iso(n.postTime),
            raw = if (withTitle) "[$title] ${n.text}" else n.text,
        )
    }
}
