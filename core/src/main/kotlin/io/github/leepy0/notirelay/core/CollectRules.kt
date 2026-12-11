package io.github.leepy0.notirelay.core

/** 알림을 어떻게 처리할지 */
enum class Verdict(val label: String) {
    /** 결제 기록으로 저장 */
    SAVE("저장"),
    /** 기록하지 않음 (광고, 꺼 둔 대상 등) */
    DROP("버림"),
    /** 금액은 있지만 수집 대상이 아님: 나중에 규칙에 반영할 후보 */
    CANDIDATE("후보"),
}

data class Decision(
    val verdict: Verdict,
    /** 판정 이유 (원본 로그에 표시) */
    val reason: String,
    /** SAVE일 때 기록의 src 값 */
    val src: String? = null,
    /** false면 본문을 저장하지 않는다 (목록에 없는 메신저 발신자: 발신자 이름만 남김) */
    val keepBody: Boolean = true,
)

/**
 * 수집 규칙: 알림이 결제 알림인지 판정한다.
 * null을 돌려주면 금액이 없거나 개인 대화라서 로그에도 남기지 않는다
 */
object CollectRules {
    /** 결제 알림에 나오는 낱말 */
    val PAY_WORDS = listOf("승인", "취소", "결제", "출금", "입금", "이체", "자동납부")

    /**
     * 결제 알림을 보내지 않는 앱: 금액과 "결제" 같은 낱말이 있어도 로그에도 남기지 않는다.
     * AI 비서·메신저 대화, 메일 앱 알림(주문 메일은 메일 품목 읽기로 따로 읽는다), 이 앱 자신
     */
    val NOT_PAYMENT_APPS = setOf(
        "io.github.leepy0.notirelay",
        "com.anthropic.claude", "com.anthropic.aibo",
        "com.openai.chatgpt", "com.google.android.apps.bard",
        "com.Slack", "com.discord", "org.telegram.messenger", "jp.naver.line.android",
        "com.whatsapp", "com.facebook.orca", "com.instagram.android",
        "com.google.android.gm", "com.nhn.android.mail", "com.samsung.android.email.provider",
        "com.microsoft.office.outlook", "net.daum.android.mail",
    )

    private const val WEB_SENT = "[Web발신]"
    private const val AD = "(광고)"

    fun hasPayWord(text: String): Boolean = PAY_WORDS.any { text.contains(it) }

    fun decide(n: Incoming, targets: List<Target>): Decision? {
        val body = n.text
        // 금액이 없는 알림은 결제 알림이 아니다: 로그에도 남기지 않는다
        if (!Amounts.hasAmount(body)) return null
        if (n.pkg in NOT_PAYMENT_APPS) return null

        val kakaoSenders = targets.filter { it.kind == TargetKind.KAKAO_SENDER }
        val smsApps = targets.filter { it.kind == TargetKind.SMS_APP }
        val apps = targets.filter { it.kind == TargetKind.APP }
        val isAd = body.contains(AD) || n.title.contains(AD)
        val payWord = hasPayWord(body)

        // 1) 카카오톡: 발신자 목록에 있는 알림톡만 수집
        if (n.pkg == DefaultTargets.KAKAO) {
            val sender = kakaoSenders.firstOrNull { it.key == n.title.trim() }
            return when {
                sender != null && isAd -> Decision(Verdict.DROP, "광고")
                sender != null && !sender.enabled -> Decision(Verdict.DROP, "수집 꺼짐")
                sender != null -> Decision(Verdict.SAVE, "카카오톡 발신자 목록", sender.srcValue)
                // 목록에 없는 발신자: 결제 알림처럼 보일 때만 발신자 이름을 후보로 남기고 본문은 버린다
                payWord && !isAd -> Decision(Verdict.CANDIDATE, "목록에 없는 카카오톡 발신자", keepBody = false)
                // 개인 대화는 로그에도 남기지 않는다
                else -> null
            }
        }

        // 2) 문자 앱: [Web발신] 문자만 본다 (개인 문자는 남기지 않는다)
        val sms = smsApps.firstOrNull { it.key == n.pkg }
        if (sms != null) {
            if (!body.contains(WEB_SENT)) return null
            return when {
                isAd -> Decision(Verdict.DROP, "광고")
                !sms.enabled -> Decision(Verdict.DROP, "수집 꺼짐")
                payWord -> Decision(Verdict.SAVE, "문자 [Web발신] 결제 알림", n.title.trim().ifEmpty { sms.key })
                else -> Decision(Verdict.CANDIDATE, "결제 낱말이 없는 [Web발신] 문자")
            }
        }

        if (isAd) return Decision(Verdict.DROP, "광고")

        // 3) 수집 대상 앱: 금액이 있으면 저장
        val app = apps.firstOrNull { it.key == n.pkg }
        if (app != null) {
            return if (app.enabled) Decision(Verdict.SAVE, "수집 대상 앱", app.srcValue)
            else Decision(Verdict.DROP, "수집 꺼짐")
        }

        // 4) 그 밖의 앱: 금액과 결제 낱말이 함께 있으면 저장, 금액만 있으면 후보
        return if (payWord) Decision(Verdict.SAVE, "금액과 결제 낱말", n.pkg)
        else Decision(Verdict.CANDIDATE, "수집 대상이 아닌 앱의 금액 알림")
    }
}
