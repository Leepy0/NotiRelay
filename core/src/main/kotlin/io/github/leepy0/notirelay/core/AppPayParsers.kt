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
 * 카드 간편결제는 어느 카드인지 알림에 없어 출금처를 비워 둔다. 머니·포인트 결제만 출금처를 채운다
 */
object NaverPayAppParser : Parser {
    const val PKG = "com.naverfin.payapp"

    private val PAID = Regex("""^(.+?)에서\s*([\d,]+)\s?원\s*(결제되었습니다|결제가?\s?취소되었습니다)\.?\s*(?:\(\s*결제\s?수단\s*:\s*([^)]+)\))?.*$""")

    override fun parse(n: Incoming, src: String): PaymentRecord? {
        val m = PAID.matchEntire(Texts.clean(n.text)) ?: return null
        val (merchant, digits, verb, method) = m.destructured
        val payMethod = method.trim().ifEmpty { null }
        val payFrom = payMethod?.let { if (it.contains("머니") || it.contains("포인트")) "네이버페이 머니·포인트" else null }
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
