package io.github.leepy0.notirelay.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** 토스·네이버페이 앱 알림. 값은 모두 가짜 */
class AppPayParsersTest {
    private val t = LocalDateTime.of(2026, 12, 12, 11, 19, 35).atZone(Times.SEOUL).toInstant().toEpochMilli()

    private fun toss(title: String, text: String) = Parsers.toRecord(Incoming(TossParser.PKG, title, text, t), TossParser.PKG)

    private fun npay(text: String) = Parsers.toRecord(Incoming(NaverPayAppParser.PKG, "네이버페이", text, t), NaverPayAppParser.PKG)

    @Test
    fun 토스_카드_결제는_제목의_금액을_쓰고_잔액은_무시() {
        val r = toss("12,300원 결제", "모임 카드 | (주)한빛상회 잔액 98,700원")
        assertEquals(RecordType.APPROVAL, r.type)
        assertEquals(12300L, r.amount)
        assertEquals("(주)한빛상회", r.merchant)
        assertEquals("카드", r.payMethod)
        assertEquals("토스뱅크 모임 카드", r.payFrom)
        assertEquals("2026-12-12T11:19:35+09:00", r.at)
        assertNull(r.raw)
    }

    @Test
    fun 토스_취소() {
        val r = toss("12,300원 결제 취소", "모임 카드 | 한빛상회 잔액 111,000원")
        assertEquals(RecordType.CANCEL, r.type)
        assertEquals(12300L, r.amount)
    }

    @Test
    fun 토스_제목에_금액이_없으면_unknown이고_잔액을_금액으로_쓰지_않는다() {
        val r = toss("토스", "모임 카드 | 한빛상회 잔액 98,700원")
        assertEquals(RecordType.UNKNOWN, r.type)
        assertNull(r.amount)
        assertEquals("[토스] 모임 카드 | 한빛상회 잔액 98,700원", r.raw)
    }

    @Test
    fun 토스_카드가_아닌_알림은_unknown() {
        val r = toss("5,000원 입금", "홍길동 → 내 통장 잔액 10,000원")
        assertEquals(RecordType.UNKNOWN, r.type)
        assertEquals(5000L, r.amount)
    }

    @Test
    fun 네이버페이_카드_간편결제() {
        val r = npay("‎(주)한빛랜드에서 30,900원 결제되었습니다. (결제 수단: 카드 간편결제)")
        assertEquals(RecordType.APPROVAL, r.type)
        assertEquals(30900L, r.amount)
        assertEquals("(주)한빛랜드", r.merchant)
        assertEquals("카드 간편결제", r.payMethod)
        assertNull(r.payFrom)
    }

    @Test
    fun 네이버페이_머니_결제와_취소() {
        val money = npay("한빛서점에서 4,500원 결제되었습니다. (결제 수단: 네이버페이 머니)")
        assertEquals("네이버페이 머니·포인트", money.payFrom)
        val cancel = npay("한빛서점에서 4,500원 결제가 취소되었습니다.")
        assertEquals(RecordType.CANCEL, cancel.type)
        assertEquals(4500L, cancel.amount)
        assertNull(cancel.payMethod)
    }

    @Test
    fun 제목이_본문에_있으면_원문에_다시_붙이지_않는다() {
        val n = Incoming("com.example.pay", "알림", "알림 3,000원 적립", t)
        assertEquals("알림 3,000원 적립", Parsers.unknown(n, "com.example.pay").raw)
    }
}
