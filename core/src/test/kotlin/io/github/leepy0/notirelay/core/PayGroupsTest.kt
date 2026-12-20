package io.github.leepy0.notirelay.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PayGroupsTest {
    @Test
    fun `분류 표는 저장했다 다시 읽어도 같다`() {
        val map = mapOf("가나카드 1234" to PayGroups.LIVING, "다라은행" to PayGroups.PERSONAL, "마바카드" to PayGroups.SPECIAL)
        assertEquals(map, PayGroups.decode(PayGroups.encode(map)))
        assertEquals("""{"groups":{"가나카드 1234":"생활비","다라은행":"개인","마바카드":"특수"}}""", PayGroups.encode(map))
    }

    @Test
    fun `깨진 값이나 모르는 분류는 버린다`() {
        assertEquals(emptyMap<String, String>(), PayGroups.decode("not json"))
        assertEquals(emptyMap<String, String>(), PayGroups.decode(null))
        assertEquals(mapOf("가" to "개인"), PayGroups.decode("""{"groups":{"가":"개인","나":"기타"}}"""))
    }

    @Test
    fun `출금처 이름으로 분류를 짐작한다`() {
        assertEquals(PayGroups.LIVING, PayGroups.guess("토스뱅크 생활비 카드"))
        assertEquals(PayGroups.PERSONAL, PayGroups.guess("토스뱅크 용돈 카드"))
        assertEquals(null, PayGroups.guess("삼성카드 1234"))
    }

    private fun rec(type: String, amount: Long, from: String?) = PaymentRecord(src = "x", type = type, amount = amount, payFrom = from, at = "2026-12-12T10:00:00+09:00")

    @Test
    fun `분류별 합계는 취소를 빼고 입출금과 충전은 세지 않는다`() {
        val groups = mapOf("가나카드" to PayGroups.LIVING, "다라카드" to PayGroups.PERSONAL)
        val sums = Spending.byGroup(
            listOf(
                rec(RecordType.APPROVAL, 17000, "가나카드"),
                rec(RecordType.APPROVAL, 5000, "가나카드"),
                rec(RecordType.CANCEL, 2000, "가나카드"),
                rec(RecordType.AUTOPAY, 7890, "다라카드"),
                rec(RecordType.APPROVAL, 3000, null),
                rec(RecordType.CHARGE, 10000, "새마을금고 1234"),
                rec(RecordType.UNKNOWN, 999, null),
            ),
            groups,
        )
        assertEquals(listOf(PayGroups.PERSONAL, PayGroups.LIVING, Spending.UNGROUPED), sums.keys.toList())
        assertEquals(20000L, sums[PayGroups.LIVING])
        assertEquals(7890L, sums[PayGroups.PERSONAL])
        assertEquals(3000L, sums[Spending.UNGROUPED])
    }

    @Test
    fun `사용자가 정한 키워드로 분류하고 저장했다 다시 읽는다`() {
        val kw = mapOf(PayGroups.PERSONAL to listOf("용돈", "내 카드"), PayGroups.LIVING to listOf("생활비"), PayGroups.SPECIAL to listOf("경조사"))
        assertEquals(kw, PayGroups.decodeKeywords(PayGroups.encodeKeywords(kw)))
        assertEquals(PayGroups.PERSONAL, PayGroups.guess("토스뱅크 내 카드", kw))
        assertEquals(PayGroups.SPECIAL, PayGroups.guess("가나은행 경조사 통장", kw))
        assertEquals(null, PayGroups.guess("토스뱅크 용돈 카드", mapOf(PayGroups.PERSONAL to emptyList())))
        // 저장한 적 없거나 깨진 값은 기본값, 빈 키워드와 모르는 분류는 버린다
        assertEquals(PayGroups.DEFAULT_KEYWORDS, PayGroups.decodeKeywords(null))
        assertEquals(listOf("용돈"), PayGroups.decodeKeywords("""{"개인":["용돈"," ",""],"기타":["x"]}""")[PayGroups.PERSONAL])
        assertEquals(null, PayGroups.cleanKeyword("  "))
        assertEquals("용돈", PayGroups.cleanKeyword(" 용돈 "))
        assertEquals(
            """{"groups":{"가":"개인"},"keywords":{"개인":["용돈","새마을금고","네이버페이"],"생활비":["생활비"],"특수":[]}}""",
            PayGroups.encode(mapOf("가" to "개인"), PayGroups.DEFAULT_KEYWORDS),
        )
    }

    @Test
    fun `새마을금고와 네이버페이 머니 결제는 개인으로 분류한다`() {
        assertEquals(PayGroups.PERSONAL, PayGroups.guess("새마을금고 1**3"))
        assertEquals(PayGroups.PERSONAL, PayGroups.guess("네이버페이 머니카드"))
        assertEquals(PayGroups.PERSONAL, PayGroups.guess("네이버페이 계좌"))
        assertEquals(PayGroups.LIVING, PayGroups.guess("토스뱅크 생활비 카드"))
        // 이미 저장한 키워드에 한 번 더하고, 다른 분류에 있으면 그대로
        val saved = mapOf(PayGroups.PERSONAL to listOf("용돈"), PayGroups.LIVING to listOf("생활비", "새마을금고"), PayGroups.SPECIAL to emptyList())
        val merged = PayGroups.withMgNaverpay(saved)
        assertEquals(listOf("용돈", "네이버페이"), merged[PayGroups.PERSONAL])
        assertEquals(listOf("생활비", "새마을금고"), merged[PayGroups.LIVING])
        assertEquals(merged, PayGroups.withMgNaverpay(merged))
    }

    @Test
    fun `출금처별 합계와 지출에서 뺀 것`() {
        val groups = mapOf("가나카드" to PayGroups.LIVING, "다라카드" to PayGroups.LIVING)
        val list = listOf(
            rec(RecordType.APPROVAL, 17000, "가나카드"),
            rec(RecordType.APPROVAL, 30000, "다라카드"),
            rec(RecordType.CANCEL, 2000, "가나카드"),
            rec(RecordType.APPROVAL, 3000, null),
            rec(RecordType.CHARGE, 10000, "마바은행"),
            rec(RecordType.CHARGE, 5000, "마바은행"),
            rec(RecordType.DEPOSIT, 1000, "마바은행"),
            rec(RecordType.UNKNOWN, 999, null),
        )
        val by = Spending.byGroupAndFrom(list, groups)
        assertEquals(listOf("다라카드" to 30000L, "가나카드" to 15000L), by[PayGroups.LIVING])
        assertEquals(listOf(Spending.UNKNOWN_FROM to 3000L), by[Spending.UNGROUPED])
        val ex = Spending.excluded(list)
        assertEquals(mapOf(RecordType.CHARGE to 15000L, RecordType.DEPOSIT to 1000L), ex.account)
        assertEquals(listOf(RecordType.CHARGE, RecordType.DEPOSIT), ex.account.keys.toList())
        assertEquals(1, ex.unknown)
    }
}
