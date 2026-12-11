package io.github.leepy0.notirelay.core

/**
 * 삼성카드 카카오톡 알림톡 3종 (승인·취소·자동결제).
 * 이름, 광고 줄은 버리고 카드 끝 4자리만 남긴다. 줄 구성이 다르면 null (unknown으로 저장됨)
 */
object SamsungCardParser : Parser {
    // 승인: "삼성0306승인 이*영" / "1,400원 일시불" / "12/11 19:38 가맹점" / "결제예정4,594,483원"
    private val APPROVAL_HEAD = Regex("""^삼성(\d{4})승인(?:\s+.*)?$""")
    private val APPROVAL_AMOUNT = Regex("""^([\d,]+)원\s+(일시불|(\d+)개월)$""")
    private val APPROVAL_WHEN = Regex("""^(\d{1,2})/(\d{1,2})\s+(\d{1,2}):(\d{2})\s+(.+)$""")
    private val DUE_TOTAL = Regex("""^결제예정\s?([\d,]+)원$""")

    // 취소: "[삼성카드]3092취소" / "11/11 가맹점" / "-140,540원"
    private val CANCEL_HEAD = Regex("""^\[삼성카드]\s?(\d{4})취소$""")
    private val CANCEL_WHAT = Regex("""^(\d{1,2})/(\d{1,2})\s+(.+)$""")
    private val CANCEL_AMOUNT = Regex("""^-\s?([\d,]+)원$""")

    // 자동결제: "[삼성카드]2149" / "자동결제 11/02접수" / "가맹점" / "18,500원"
    private val AUTO_HEAD = Regex("""^\[삼성카드]\s?(\d{4})$""")
    private val AUTO_DATE = Regex("""^자동결제\s+(\d{1,2})/(\d{1,2})\s?접수$""")
    private val PLAIN_AMOUNT = Regex("""^([\d,]+)원$""")

    override fun parse(n: Incoming, src: String): PaymentRecord? {
        val lines = n.text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        return approval(lines, n, src) ?: cancel(lines, n, src) ?: autopay(lines, n, src)
    }

    private fun approval(lines: List<String>, n: Incoming, src: String): PaymentRecord? {
        if (lines.size < 3) return null
        val head = APPROVAL_HEAD.matchEntire(lines[0]) ?: return null
        val amount = APPROVAL_AMOUNT.matchEntire(lines[1]) ?: return null
        val whenLine = APPROVAL_WHEN.matchEntire(lines[2]) ?: return null
        val (mo, d, h, mi, merchant) = whenLine.destructured
        val date = Times.resolveDate(mo.toInt(), d.toInt(), n.postTime) ?: return null
        val at = runCatching { date.atTime(h.toInt(), mi.toInt()) }.getOrNull() ?: return null
        val due = lines.getOrNull(3)?.let { DUE_TOTAL.matchEntire(it) }?.groupValues?.get(1)?.let(Amounts::parse)
        return PaymentRecord(
            src = src,
            type = RecordType.APPROVAL,
            cardLast4 = head.groupValues[1],
            payMethod = "카드",
            payFrom = "삼성카드 ${head.groupValues[1]}",
            amount = Amounts.parse(amount.groupValues[1]) ?: return null,
            installment = amount.groupValues[3].toIntOrNull() ?: 0,
            at = Times.iso(at),
            merchant = merchant.trim(),
            dueTotal = due,
        )
    }

    private fun cancel(lines: List<String>, n: Incoming, src: String): PaymentRecord? {
        if (lines.size < 3) return null
        val head = CANCEL_HEAD.matchEntire(lines[0]) ?: return null
        val what = CANCEL_WHAT.matchEntire(lines[1]) ?: return null
        val amount = CANCEL_AMOUNT.matchEntire(lines[2]) ?: return null
        val (mo, d, merchant) = what.destructured
        val orig = Times.resolveDate(mo.toInt(), d.toInt(), n.postTime) ?: return null
        return PaymentRecord(
            src = src,
            type = RecordType.CANCEL,
            cardLast4 = head.groupValues[1],
            payMethod = "카드",
            payFrom = "삼성카드 ${head.groupValues[1]}",
            amount = Amounts.parse(amount.groupValues[1]) ?: return null,
            // 취소 알림에는 시각이 없어 알림 수신 시각을 쓴다
            at = Times.iso(n.postTime),
            origDate = orig.toString(),
            merchant = merchant.trim(),
        )
    }

    private fun autopay(lines: List<String>, n: Incoming, src: String): PaymentRecord? {
        if (lines.size < 4) return null
        val head = AUTO_HEAD.matchEntire(lines[0]) ?: return null
        val date = AUTO_DATE.matchEntire(lines[1]) ?: return null
        val amount = PLAIN_AMOUNT.matchEntire(lines[3]) ?: return null
        val orig = Times.resolveDate(date.groupValues[1].toInt(), date.groupValues[2].toInt(), n.postTime) ?: return null
        return PaymentRecord(
            src = src,
            type = RecordType.AUTOPAY,
            cardLast4 = head.groupValues[1],
            payMethod = "카드",
            payFrom = "삼성카드 ${head.groupValues[1]}",
            amount = Amounts.parse(amount.groupValues[1]) ?: return null,
            at = Times.iso(n.postTime),
            origDate = orig.toString(),
            merchant = lines[2],
        )
    }
}
