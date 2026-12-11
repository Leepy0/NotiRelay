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
}
