package io.github.leepy0.notirelay.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 결제수단 분류: 출금처(pay_from 값: "삼성카드 1234", "새마을금고" 등)마다 개인·생활비·특수 중 하나.
 * 폰에서 고르고 Drive `NotiRelay/meta/pay_groups.json`에 통째로 올린다.
 * 기록 줄에는 분류를 넣지 않는다 (분류를 바꿔도 지난 파일을 다시 올릴 필요가 없게, 분석 쪽에서 pay_from으로 잇는다)
 */
object PayGroups {
    const val PERSONAL = "개인"
    const val LIVING = "생활비"
    const val SPECIAL = "특수"
    val ALL = listOf(PERSONAL, LIVING, SPECIAL)

    /** 출금처 이름으로 짐작한 분류 (예: "토스뱅크 생활비 카드" → 생활비). 짐작할 수 없으면 null */
    fun guess(payFrom: String): String? = when {
        payFrom.contains("생활비") -> LIVING
        payFrom.contains("용돈") -> PERSONAL
        else -> null
    }

    /** {"groups":{"삼성카드 1234":"생활비", ...}} */
    fun encode(groups: Map<String, String>): String = JsonObject(
        mapOf("groups" to JsonObject(groups.toSortedMap().mapValues { JsonPrimitive(it.value) })),
    ).toString()

    /** 읽지 못하거나 모르는 분류 값은 버린다 */
    fun decode(text: String?): Map<String, String> {
        if (text.isNullOrBlank()) return emptyMap()
        return runCatching {
            Jsonl.json.parseToJsonElement(text).jsonObject["groups"]?.jsonObject.orEmpty()
                .mapNotNull { (k, v) -> v.jsonPrimitive.contentOrNull?.takeIf { it in ALL }?.let { k to it } }
                .toMap()
        }.getOrDefault(emptyMap())
    }
}

/** 분류별 지출 합계 */
object Spending {
    /** 분류를 정하지 않았거나 출금처를 모르는 기록 */
    const val UNGROUPED = "미분류"

    /** 지출로 세는 금액: 승인·자동결제는 더하고 취소는 뺀다. 입출금·충전·unknown은 세지 않는다 (null) */
    fun signed(r: PaymentRecord): Long? = when (r.type) {
        RecordType.APPROVAL, RecordType.AUTOPAY -> r.amount
        RecordType.CANCEL -> r.amount?.let { -it }
        else -> null
    }

    fun groupOf(r: PaymentRecord, groups: Map<String, String>): String = r.payFrom?.let { groups[it] } ?: UNGROUPED

    /** 분류별 합계. 순서는 개인·생활비·특수·미분류, 센 기록이 있는 분류만 */
    fun byGroup(records: List<PaymentRecord>, groups: Map<String, String>): Map<String, Long> {
        val sums = HashMap<String, Long>()
        for (r in records) {
            val v = signed(r) ?: continue
            sums.merge(groupOf(r, groups), v) { a, b -> a + b }
        }
        return (PayGroups.ALL + UNGROUPED).filter { it in sums }.associateWith { sums.getValue(it) }
    }
}
