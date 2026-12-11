package io.github.leepy0.notirelay.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CollectRulesTest {
    private val targets = DefaultTargets.all

    private fun decide(pkg: String, title: String, text: String) =
        CollectRules.decide(Incoming(pkg, title, text, 0L), targets)

    @org.junit.Test
    fun `AI 비서와 메일 앱 알림은 금액과 결제 낱말이 있어도 버린다`() {
        org.junit.Assert.assertNull(decide("com.anthropic.aibo", "Claude", "결제 알림 정리가 끝났어요. 합계 6,142,910원"))
        org.junit.Assert.assertNull(decide("com.google.android.gm", "쿠팡", "주문하신 상품 결제 8,900원"))
    }

    @Test
    fun 금액이_없으면_로그에도_남기지_않는다() {
        assertNull(decide("viva.republica.toss", "토스", "새로운 소식이 있어요"))
    }

    @Test
    fun 카카오톡_삼성카드는_저장() {
        val d = decide(DefaultTargets.KAKAO, "삼성카드", "삼성1234승인 홍*동\n1,400원 일시불")!!
        assertEquals(Verdict.SAVE, d.verdict)
        assertEquals("samsungcard", d.src)
    }

    @Test
    fun 카카오톡_개인_대화는_금액이_있어도_남기지_않는다() {
        assertNull(decide(DefaultTargets.KAKAO, "김철수", "어제 밥값 12,000원 보내줄게"))
    }

    @Test
    fun 카카오톡_목록에_없는_발신자는_본문_없이_후보() {
        val d = decide(DefaultTargets.KAKAO, "한빛카드", "한빛카드 승인 12,000원")!!
        assertEquals(Verdict.CANDIDATE, d.verdict)
        assertFalse(d.keepBody)
    }

    @Test
    fun 문자는_Web발신_결제만_저장() {
        val pkg = "com.samsung.android.messaging"
        assertNull(decide(pkg, "엄마", "용돈 50,000원 보냈다"))
        val d = decide(pkg, "1588-0000", "[Web발신]\n한빛카드 승인 12,000원 일시불")!!
        assertEquals(Verdict.SAVE, d.verdict)
        assertEquals("1588-0000", d.src)
        assertEquals(Verdict.CANDIDATE, decide(pkg, "1588-0000", "[Web발신]\n관리비 124,300원 안내")!!.verdict)
    }

    @Test
    fun 광고는_버린다() {
        assertEquals(Verdict.DROP, decide("com.coupang.mobile", "쿠팡", "(광고) 오늘만 9,900원 특가")!!.verdict)
    }

    @Test
    fun 수집_대상_앱은_금액만_있어도_저장() {
        val d = decide("viva.republica.toss", "토스", "한빛카페에서 6,300원 결제했어요")!!
        assertEquals(Verdict.SAVE, d.verdict)
        assertEquals("viva.republica.toss", d.src)
    }

    @Test
    fun 꺼_둔_대상은_버린다() {
        val off = targets.map { if (it.key == "viva.republica.toss") it.copy(enabled = false) else it }
        val d = CollectRules.decide(Incoming("viva.republica.toss", "토스", "6,300원 결제", 0L), off)!!
        assertEquals(Verdict.DROP, d.verdict)
    }

    @Test
    fun 그_밖의_앱은_결제_낱말이_있으면_저장_없으면_후보() {
        assertEquals(Verdict.SAVE, decide("com.example.shop", "가게", "15,000원 결제 완료")!!.verdict)
        assertEquals(Verdict.CANDIDATE, decide("com.example.shop", "가게", "적립금 1,000원 도착")!!.verdict)
    }
}
