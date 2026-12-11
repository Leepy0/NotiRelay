package io.github.leepy0.notirelay.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class SamsungCardParserTest {
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        LocalDateTime.of(y, mo, d, h, mi, s).atZone(Times.SEOUL).toInstant().toEpochMilli()

    private fun noti(text: String, postTime: Long) = Incoming(DefaultTargets.KAKAO, "삼성카드", text, postTime)

    @Test
    fun 승인_일시불() {
        val n = noti("삼성1234승인 홍*동\n1,400원 일시불\n12/11 19:38 시청앞 공영주차장\n결제예정352,100원", at(2026, 12, 11, 19, 38, 12))
        val r = Parsers.toRecord(n, DefaultTargets.SRC_SAMSUNGCARD)
        assertEquals(RecordType.APPROVAL, r.type)
        assertEquals("1234", r.cardLast4)
        assertEquals("카드", r.payMethod)
        assertEquals("삼성카드 1234", r.payFrom)
        assertEquals(1400L, r.amount)
        assertEquals(0, r.installment)
        assertEquals("2026-12-11T19:38:00+09:00", r.at)
        assertEquals("시청앞 공영주차장", r.merchant)
        assertEquals(352100L, r.dueTotal)
        assertNull(r.raw)
        assertNull(r.origDate)
    }

    @Test
    fun 승인_할부() {
        val n = noti("삼성1234승인 홍*동\n360,000원 3개월\n12/11 09:05 한빛가전\n결제예정712,100원", at(2026, 12, 11, 9, 5))
        val r = Parsers.toRecord(n, DefaultTargets.SRC_SAMSUNGCARD)
        assertEquals(3, r.installment)
        assertEquals(360000L, r.amount)
    }

    @Test
    fun 취소는_수신_시각과_원거래일() {
        val n = noti("[삼성카드]1234취소\n11/11 늘푸른약국\n-140,540원\n(광고) 이벤트 안내", at(2026, 12, 11, 13, 7, 30))
        val r = Parsers.toRecord(n, DefaultTargets.SRC_SAMSUNGCARD)
        assertEquals(RecordType.CANCEL, r.type)
        assertEquals(140540L, r.amount)
        assertEquals("2026-12-11T13:07:30+09:00", r.at)
        assertEquals("2026-11-11", r.origDate)
        assertEquals("늘푸른약국", r.merchant)
        assertNull(r.installment)
    }

    @Test
    fun 자동결제() {
        val n = noti("[삼성카드]1234\n자동결제 11/02접수\n도시가스 자동납부\n18,500원", at(2026, 11, 3, 8, 0))
        val r = Parsers.toRecord(n, DefaultTargets.SRC_SAMSUNGCARD)
        assertEquals(RecordType.AUTOPAY, r.type)
        assertEquals(18500L, r.amount)
        assertEquals("2026-11-02", r.origDate)
        assertEquals("도시가스 자동납부", r.merchant)
        assertEquals("2026-11-03T08:00:00+09:00", r.at)
    }

    @Test
    fun 해가_바뀐_뒤_온_12월_취소는_지난해() {
        val n = noti("[삼성카드]1234취소\n12/30 한빛문고\n-9,000원", at(2027, 1, 2, 10, 0))
        assertEquals("2026-12-30", Parsers.toRecord(n, DefaultTargets.SRC_SAMSUNGCARD).origDate)
    }

    @Test
    fun 형식이_다르면_unknown에_원문() {
        val text = "삼성카드 결제일 안내\n12월 결제금액 352,100원"
        val r = Parsers.toRecord(noti(text, at(2026, 12, 11, 9, 0)), DefaultTargets.SRC_SAMSUNGCARD)
        assertEquals(RecordType.UNKNOWN, r.type)
        assertEquals(text, r.raw)
        assertEquals(352100L, r.amount)
    }

    @Test
    fun jsonl은_null_필드를_뺀다() {
        val n = noti("삼성1234승인 홍*동\n1,400원 일시불\n12/11 19:38 시청앞 공영주차장\n결제예정352,100원", at(2026, 12, 11, 19, 38))
        val line = Jsonl.encode(Parsers.toRecord(n, DefaultTargets.SRC_SAMSUNGCARD))
        assertEquals(
            """{"src":"samsungcard","type":"승인","card_last4":"1234","pay_method":"카드","pay_from":"삼성카드 1234","amount":1400,"installment":0,"at":"2026-12-11T19:38:00+09:00","merchant":"시청앞 공영주차장","due_total":352100}""",
            line,
        )
        assertEquals(1400L, Jsonl.decode(line).amount)
    }
}
