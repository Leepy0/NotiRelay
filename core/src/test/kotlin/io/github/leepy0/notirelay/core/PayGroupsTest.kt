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
}
