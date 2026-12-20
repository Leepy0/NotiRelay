package io.github.leepy0.notirelay.core

/**
 * 토스 앱의 카드 결제 알림.
 * 본문은 "<카드 이름> | <가맹점> 잔액 <잔액>원" 형식이고, 결제 금액은 제목에 온다.
 * 본문의 금액은 결제 뒤 잔액이라 결제 금액으로 쓰지 않는다. 제목에 금액이 없으면 null (unknown으로 저장됨)
 */
object TossParser : Parser {
    const val PKG = "viva.republica.toss"

    // 예: "생활비 카드 | 가맹점 이름 잔액 12,345원"
    private val CARD_BODY = Regex("""^(.*카드)\s*\|\s*(.+?)\s+잔액\s*[\d,]+\s?원$""")

    override fun parse(n: Incoming, src: String): PaymentRecord? {
        val body = CARD_BODY.matchEntire(Texts.clean(n.text)) ?: return null
        val (card, merchant) = body.destructured
        val title = Texts.clean(n.title)
        val amount = Amounts.first(Amounts.withoutBalance(title)) ?: return null
        val cancel = title.contains("취소")
        return PaymentRecord(
            src = src,
            type = if (cancel) RecordType.CANCEL else RecordType.APPROVAL,
            payMethod = "카드",
            payFrom = "토스뱅크 ${card.trim()}",
            amount = amount,
            at = Times.iso(n.postTime),
            merchant = merchant.trim(),
        )
    }
}

/**
 * 네이버페이 앱의 결제 알림.
 * 예: "가맹점에서 30,900원 결제되었습니다. (결제 수단: 카드 간편결제)"
 * 카드 간편결제는 어느 카드인지 알림에 없어 출금처를 비워 둔다. 머니·포인트와 계좌 결제만 출금처를 채운다
 */
object NaverPayAppParser : Parser {
    const val PKG = "com.naverfin.payapp"

    private val PAID = Regex("""^(.+?)에서\s*([\d,]+)\s?원\s*(결제되었습니다|결제가?\s?취소되었습니다)\.?\s*(?:\(\s*결제\s?수단\s*:\s*([^)]+)\))?.*$""")

    override fun parse(n: Incoming, src: String): PaymentRecord? {
        val m = PAID.matchEntire(Texts.clean(n.text)) ?: return null
        val (merchant, digits, verb, method) = m.destructured
        val payMethod = method.trim().ifEmpty { null }
        // 머니·포인트와 계좌 간편결제는 네이버페이에 연결한 계좌에서 나간다. 카드 간편결제는 어느 카드인지 알 수 없다
        val payFrom = payMethod?.let {
            when {
                it.contains("머니") || it.contains("포인트") -> "네이버페이 머니·포인트"
                it.contains("계좌") -> "네이버페이 계좌"
                else -> null
            }
        }
        return PaymentRecord(
            src = src,
            type = if (verb.contains("취소")) RecordType.CANCEL else RecordType.APPROVAL,
            payMethod = payMethod,
            payFrom = payFrom,
            amount = Amounts.parse(digits) ?: return null,
            at = Times.iso(n.postTime),
            merchant = merchant.trim(),
        )
    }
}

/** 알림 문구 정리 */
object Texts {
    /** 보이지 않는 방향 표시 문자(U+200E 등)를 지우고, 여러 줄은 한 줄로 */
    fun clean(s: String): String =
        s.replace(Regex("[​-‏‪-‮⁦-⁩﻿]"), "")
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
}

/**
 * 네이버 앱의 네이버페이 결제 알림. 예: "네이버페이 머니카드 7,400원 결제하였습니다."
 * 가맹점은 없고 결제수단 이름만 온다. 같은 결제를 네이버페이 앱이 가맹점과 함께 알리면 한 줄로 합친다 (Dedupe)
 */
object NaverAppParser : Parser {
    const val PKG = "com.nhn.android.search"

    private val PAID = Regex("""^(네이버페이[^\d]*?)\s*([\d,]+)\s?원\s*(?:이\s*)?(결제하였습니다|결제되었습니다|결제가?\s?취소되었습니다|취소되었습니다)\.?$""")

    override fun parse(n: Incoming, src: String): PaymentRecord? {
        val m = PAID.matchEntire(Texts.clean(n.text)) ?: return null
        val (name, digits, verb) = m.destructured
        val from = name.trim().takeIf { it != "네이버페이" }
        return PaymentRecord(
            src = src,
            type = if (verb.contains("취소")) RecordType.CANCEL else RecordType.APPROVAL,
            payMethod = if (from?.contains("카드") == true) "카드" else "간편결제",
            payFrom = from,
            amount = Amounts.parse(digits) ?: return null,
            at = Times.iso(n.postTime),
        )
    }
}

/**
 * 새마을금고 입출금 문자 (발신자 이름이 기기마다 달라 본문으로 알아본다).
 * 예: "[Web발신] <새마을금고>123456**7 적요 출금10,000 잔액50,000원 12/12 15:32"
 * 금액 뒤에 "원"이 없고 잔액이 함께 오므로 출금·입금 금액만 쓴다. 충전 출금은 따로 구분한다
 */
object MgBankParser : Parser {
    private val MOVE = Regex(
        """<\s*(?:MG)?새마을금고\s*>\s*(\S+)\s+(.*?)\s*(출금|입금)\s*([\d,]+)\s?원?\s+잔액\s*[\d,]+\s?원\s*(\d{1,2})/(\d{1,2})\s+(\d{1,2}):(\d{2})""",
    )

    override fun parse(n: Incoming, src: String): PaymentRecord? {
        val m = MOVE.find(Texts.clean(n.text)) ?: return null
        val (account, memo, dir, digits, mo, d) = m.destructured
        val h = m.groupValues[7].toInt()
        val mi = m.groupValues[8].toInt()
        val date = Times.resolveDate(mo.toInt(), d.toInt(), n.postTime) ?: return null
        val at = runCatching { date.atTime(h, mi) }.getOrNull() ?: return null
        val type = when {
            dir == "입금" -> RecordType.DEPOSIT
            memo.contains("충전") -> RecordType.CHARGE
            else -> RecordType.WITHDRAW
        }
        return PaymentRecord(
            src = src,
            type = type,
            payMethod = "계좌",
            // 계좌번호는 끝 4자리만 남긴다 (문자에서 이미 가운데가 가려져 온다)
            payFrom = "새마을금고 ${account.takeLast(4)}",
            amount = Amounts.parse(digits) ?: return null,
            at = Times.iso(at),
            merchant = memo.trim().ifEmpty { null },
        )
    }
}

/**
 * 같은 결제를 여러 앱이 알릴 때 한 줄로 합친다 (예: 토스 카드 알림 + 네이버페이 알림).
 * 출처가 다르고, 종류와 금액이 같고, 받은 시각이 3분 안이면 같은 결제로 본다
 */
object Dedupe {
    const val WINDOW_MS = 3 * 60_000L

    private val TYPES = setOf(RecordType.APPROVAL, RecordType.CANCEL)

    fun same(keep: PaymentRecord, other: PaymentRecord, gapMs: Long): Boolean =
        keep.type in TYPES && other.type == keep.type &&
            keep.amount != null && keep.amount == other.amount &&
            other.src != keep.src && other.src !in keep.alsoSrc.orEmpty() &&
            kotlin.math.abs(gapMs) <= WINDOW_MS

    /** keep에 비어 있는 값을 other로 채운다. 출금처는 알 수 있는 쪽을 쓰고, 결제수단도 그 쪽을 따른다 */
    fun merge(keep: PaymentRecord, other: PaymentRecord): PaymentRecord {
        val fromOther = keep.payFrom == null && other.payFrom != null
        return keep.copy(
            alsoSrc = (keep.alsoSrc.orEmpty() + other.src + other.alsoSrc.orEmpty()).distinct(),
            cardLast4 = keep.cardLast4 ?: other.cardLast4,
            payMethod = if (fromOther) other.payMethod else keep.payMethod ?: other.payMethod,
            payFrom = keep.payFrom ?: other.payFrom,
            installment = keep.installment ?: other.installment,
            merchant = keep.merchant ?: other.merchant,
            dueTotal = keep.dueTotal ?: other.dueTotal,
            item = keep.item ?: other.item,
        )
    }
}

/**
 * 토스뱅크 카카오톡 알림톡. 예:
 * "[토스뱅크] 체크카드 국내 결제" / "홍*동님의 생활비 카드" / "5,000원 결제 | 가맹점" / "잔액 165,466원"
 * 카드 주인 이름은 버리고 카드 이름만 출금처로 쓴다 (토스 앱 알림과 같은 "토스뱅크 <카드 이름>")
 */
object TossBankKakaoParser : Parser {
    const val SENDER = "토스뱅크"

    private val CARD = Regex("""^(?:.+님의\s+)?(.*카드)$""")
    private val PAID = Regex("""^([\d,]+)\s?원\s*(결제\s?취소|취소|결제)\s*\|\s*(.+)$""")

    override fun parse(n: Incoming, src: String): PaymentRecord? {
        val lines = n.text.lines().map { Texts.clean(it) }.filter { it.isNotEmpty() }
        val head = lines.firstOrNull() ?: return null
        if (!head.startsWith("[토스뱅크]")) return null
        val paidAt = lines.indexOfFirst { PAID.matches(it) }
        if (paidAt < 1) return null
        val paid = PAID.matchEntire(lines[paidAt])!!
        val card = CARD.matchEntire(lines[paidAt - 1])?.groupValues?.get(1)?.trim() ?: return null
        val (digits, verb, merchant) = paid.destructured
        val cancel = verb.contains("취소") || head.contains("취소")
        return PaymentRecord(
            src = src,
            type = if (cancel) RecordType.CANCEL else RecordType.APPROVAL,
            payMethod = "카드",
            payFrom = "토스뱅크 $card",
            amount = Amounts.parse(digits) ?: return null,
            at = Times.iso(n.postTime),
            merchant = merchant.trim(),
        )
    }
}
