package io.github.leepy0.notirelay.core

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 알림 한 건에서 뽑아낸 값 (안드로이드 타입 없이 다루기 위한 모델) */
data class Incoming(
    /** 알림을 올린 앱의 패키지 이름 */
    val pkg: String,
    /** 알림 제목 (카카오톡·문자에서는 발신자 이름) */
    val title: String,
    /** 알림 본문 (EXTRA_BIG_TEXT 우선) */
    val text: String,
    /** 알림이 올라온 시각 (epoch 밀리초) */
    val postTime: Long,
)

/** 결제 기록 종류. 저장 값은 한글 그대로 쓴다 */
object RecordType {
    const val APPROVAL = "승인"
    const val CANCEL = "취소"
    const val AUTOPAY = "자동결제"
    /** 계좌에서 나간 돈 (이체 등) */
    const val WITHDRAW = "출금"
    /** 계좌로 들어온 돈 */
    const val DEPOSIT = "입금"
    /** 간편결제 머니 충전으로 계좌에서 나간 돈. 실제 지출은 머니 결제로 따로 잡히므로 지출 합계에서 뺀다 */
    const val CHARGE = "충전"
    /** 계좌 입출금 종류 */
    val ACCOUNT = setOf(WITHDRAW, DEPOSIT, CHARGE)
    const val UNKNOWN = "unknown"
}

/**
 * Drive에 한 줄로 저장되는 결제 기록.
 * 이름, 전체 카드번호, 광고 줄은 담지 않는다. 값이 없는 필드는 줄에서 빠진다
 */
@Serializable
data class PaymentRecord(
    /** 출처: samsungcard, 그 밖에는 패키지 이름이나 발신자 이름 */
    val src: String,
    /** 같은 결제를 따로 알린 다른 출처 (한 줄로 합친 경우) */
    @SerialName("also_src") val alsoSrc: List<String>? = null,
    val type: String,
    @SerialName("card_last4") val cardLast4: String? = null,
    /** 결제수단: 카드, 계좌이체, 간편결제, 자동이체 등 */
    @SerialName("pay_method") val payMethod: String? = null,
    /** 출금처: 카드사나 은행 이름 + 끝자리 (예: 삼성카드 1234, 새마을금고 5678) */
    @SerialName("pay_from") val payFrom: String? = null,
    /** 원 단위 정수, 항상 양수 (취소도 양수, 종류로 구분) */
    val amount: Long? = null,
    /** 할부 개월 수, 일시불은 0 */
    val installment: Int? = null,
    /** 결제 시각 (ISO-8601, +09:00). 본문에 시각이 없으면 알림 수신 시각 */
    val at: String,
    /** 취소의 원거래일, 자동결제의 접수일 (YYYY-MM-DD) */
    @SerialName("orig_date") val origDate: String? = null,
    val merchant: String? = null,
    /** 승인 알림에 적힌 결제예정 금액 */
    @SerialName("due_total") val dueTotal: Long? = null,
    /** 알림에 상품명이 있을 때만 */
    val item: String? = null,
    /** 형식을 모르는 알림의 원문 (unknown일 때만) */
    val raw: String? = null,
)

/** jsonl 한 줄 직렬화 (null 필드는 생략, 한글은 그대로) */
object Jsonl {
    @OptIn(ExperimentalSerializationApi::class)
    val json = Json {
        explicitNulls = false
        encodeDefaults = false
        ignoreUnknownKeys = true
    }

    fun encode(record: PaymentRecord): String = json.encodeToString(PaymentRecord.serializer(), record)

    fun decode(line: String): PaymentRecord = json.decodeFromString(PaymentRecord.serializer(), line)
}
