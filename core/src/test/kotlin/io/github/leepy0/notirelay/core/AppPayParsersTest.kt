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
        val account = npay("한빛서점에서 4,500원 결제되었습니다. (결제 수단: 계좌 간편결제)")
        assertEquals("네이버페이 계좌", account.payFrom)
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

    private fun naver(text: String) = Parsers.toRecord(Incoming(NaverAppParser.PKG, "네이버", text, t), NaverAppParser.PKG)

    @Test
    fun 네이버앱_머니카드_결제() {
        val r = naver("네이버페이 머니카드 7,400원 결제하였습니다.")
        assertEquals(RecordType.APPROVAL, r.type)
        assertEquals(7400L, r.amount)
        assertEquals("카드", r.payMethod)
        assertEquals("네이버페이 머니카드", r.payFrom)
        assertNull(r.merchant)
    }

    private fun mg(text: String, sender: String = "MG새마을금고") = Parsers.toRecord(Incoming("com.samsung.android.messaging", sender, text, t), sender)

    @Test
    fun 새마을금고_충전_출금은_충전이고_잔액은_무시() {
        val r = mg("[Web발신]\n<새마을금고>123456**7 네이버페이충전    출금10,000 잔액50,000원 12/12 15:32")
        assertEquals(RecordType.CHARGE, r.type)
        assertEquals(10000L, r.amount)
        assertEquals("네이버페이충전", r.merchant)
        assertEquals("계좌", r.payMethod)
        assertEquals("새마을금고 6**7", r.payFrom)
        assertEquals("2026-12-12T15:32:00+09:00", r.at)
    }

    @Test
    fun 새마을금고_출금과_입금은_발신자_이름과_상관없이_읽는다() {
        val out = mg("[Web발신]\n<새마을금고>123456**7 홍길동 출금25,000원 잔액25,000원 12/11 09:05", sender = "1500-0000")
        assertEquals(RecordType.WITHDRAW, out.type)
        assertEquals(25000L, out.amount)
        assertEquals("1500-0000", out.src)
        val inn = mg("[Web발신]\n<새마을금고>123456**7 급여 입금1,000,000 잔액1,050,000원 12/10 08:00")
        assertEquals(RecordType.DEPOSIT, inn.type)
        assertEquals(1000000L, inn.amount)
    }

    @Test
    fun 다른_앱이_같은_결제를_알리면_합친다() {
        val npay = Parsers.toRecord(Incoming(NaverPayAppParser.PKG, "네이버페이", "한빛랜드에서 7,400원 결제되었습니다. (결제 수단: 카드 간편결제)", t), NaverPayAppParser.PKG)
        val card = naver("네이버페이 머니카드 7,400원 결제하였습니다.")
        assertEquals(true, Dedupe.same(npay, card, 5_000))
        val m = Dedupe.merge(npay, card)
        assertEquals("한빛랜드", m.merchant)
        assertEquals("네이버페이 머니카드", m.payFrom)
        assertEquals("카드", m.payMethod)
        assertEquals(listOf(NaverAppParser.PKG), m.alsoSrc)
        // 이미 합친 출처는 다시 합치지 않고, 금액·시간이 다르면 다른 결제
        assertEquals(false, Dedupe.same(m, card, 5_000))
        assertEquals(false, Dedupe.same(npay, card.copy(amount = 7500), 5_000))
        assertEquals(false, Dedupe.same(npay, card, Dedupe.WINDOW_MS + 1))
        // 같은 출처끼리는 합치지 않는다 (진짜 두 번 결제)
        assertEquals(false, Dedupe.same(npay, npay, 0))
    }

    private fun tossKakao(text: String) =
        Parsers.toRecord(Incoming(DefaultTargets.KAKAO, TossBankKakaoParser.SENDER, text, t), TossBankKakaoParser.SENDER)

    @Test
    fun 토스뱅크_카카오톡_체크카드_결제는_카드_이름만_출금처로() {
        val r = tossKakao("[토스뱅크] 체크카드 국내 결제\n홍*동님의 생활비 카드\n17,000원 결제 | (주)한빛랜드\n잔액 170,466원")
        assertEquals(RecordType.APPROVAL, r.type)
        assertEquals(17000L, r.amount)
        assertEquals("(주)한빛랜드", r.merchant)
        assertEquals("토스뱅크 생활비 카드", r.payFrom)
        assertEquals("카드", r.payMethod)
    }

    @Test
    fun 토스뱅크_카카오톡_취소와_모르는_형식() {
        val c = tossKakao("[토스뱅크] 체크카드 결제 취소\n홍*동님의 용돈 카드\n5,000원 결제 취소 | 한빛상회\n잔액 10,000원")
        assertEquals(RecordType.CANCEL, c.type)
        assertEquals("토스뱅크 용돈 카드", c.payFrom)
        val u = tossKakao("[토스뱅크] 이자가 들어왔어요\n1,234원")
        assertEquals(RecordType.UNKNOWN, u.type)
    }

    @Test
    fun 토스_앱과_토스뱅크_카카오톡이_같은_결제를_알리면_합친다() {
        val app = toss("17,000원 결제", "생활비 카드 | (주)한빛랜드 잔액 170,466원")
        val kakao = tossKakao("[토스뱅크] 체크카드 국내 결제\n홍*동님의 생활비 카드\n17,000원 결제 | (주)한빛랜드\n잔액 170,466원")
        assertEquals(app.payFrom, kakao.payFrom)
        assertEquals(true, Dedupe.same(app, kakao, 2_000))
    }
}
