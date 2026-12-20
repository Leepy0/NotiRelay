package io.github.leepy0.notirelay.core

import kotlinx.serialization.json.JsonArray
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

    /** 자동 분류 키워드 기본값 (사용자가 설정에서 더하고 뺄 수 있다) */
    val DEFAULT_KEYWORDS: Map<String, List<String>> =
        mapOf(PERSONAL to listOf("용돈", "새마을금고", "네이버페이"), LIVING to listOf("생활비"), SPECIAL to emptyList())

    /**
     * 개인 용돈: 새마을금고 계좌와, 그 계좌에서 충전·출금되는 네이버페이(머니카드·머니·계좌 결제).
     * 2026-12-20 사용자가 "출금처가 새마을금고, 결제수단이 네이버페이인 경우"를 개인으로 정함.
     * 네이버페이 카드 간편결제는 카드를 알 수 있을 때 그 카드 이름이 출금처가 되므로 여기에 걸리지 않는다
     */
    val MG_NAVERPAY = listOf("새마을금고", "네이버페이")

    /** 저장된 키워드에 개인 용돈 키워드를 더한다 (다른 분류에 이미 있으면 그대로 둔다) */
    fun withMgNaverpay(keywords: Map<String, List<String>>): Map<String, List<String>> {
        val used = keywords.values.flatten().toSet()
        val add = MG_NAVERPAY.filter { it !in used }
        return if (add.isEmpty()) keywords else keywords + (PERSONAL to keywords[PERSONAL].orEmpty() + add)
    }

    /** 키워드 한 개의 최대 길이 */
    const val KEYWORD_MAX = 20

    /** 입력한 키워드 정리: 앞뒤 공백을 빼고, 비었거나 너무 길면 null */
    fun cleanKeyword(text: String): String? = text.trim().takeIf { it.isNotEmpty() && it.length <= KEYWORD_MAX }

    /**
     * 출금처 이름에 키워드가 들어 있으면 그 분류 (예: "토스뱅크 생활비 카드" → 생활비). 없으면 null.
     * 두 분류의 키워드가 함께 들어 있으면 개인·생활비·특수 순서로 앞의 것
     */
    fun guess(payFrom: String, keywords: Map<String, List<String>> = DEFAULT_KEYWORDS): String? =
        ALL.firstOrNull { g -> keywords[g].orEmpty().any { it.isNotEmpty() && payFrom.contains(it) } }

    /** {"개인":["용돈"], ...} */
    fun encodeKeywords(keywords: Map<String, List<String>>): String = keywordsJson(keywords).toString()

    /** 저장한 적이 없으면 기본값. 모르는 분류와 빈 키워드는 버린다 */
    fun decodeKeywords(text: String?): Map<String, List<String>> {
        if (text.isNullOrBlank()) return DEFAULT_KEYWORDS
        return runCatching {
            val obj = Jsonl.json.parseToJsonElement(text).jsonObject
            ALL.associateWith { g ->
                (obj[g] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull?.let(::cleanKeyword) }.distinct()
            }
        }.getOrDefault(DEFAULT_KEYWORDS)
    }

    private fun keywordsJson(keywords: Map<String, List<String>>) =
        JsonObject(ALL.associateWith { g -> JsonArray(keywords[g].orEmpty().map(::JsonPrimitive)) })

    /** {"groups":{"삼성카드 1234":"생활비", ...}, "keywords":{...}}. keywords가 null이면 groups만 */
    fun encode(groups: Map<String, String>, keywords: Map<String, List<String>>? = null): String = JsonObject(
        buildMap {
            put("groups", JsonObject(groups.toSortedMap().mapValues { JsonPrimitive(it.value) }))
            if (keywords != null) put("keywords", keywordsJson(keywords))
        },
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

    /** 출금처를 모르는 결제 (네이버페이 카드 간편결제처럼 카드가 안 적힌 알림) */
    const val UNKNOWN_FROM = "출금처 모름"

    /** 분류 안에서 출금처별 합계 (금액 큰 순). 분류 순서는 byGroup과 같다 */
    fun byGroupAndFrom(records: List<PaymentRecord>, groups: Map<String, String>): Map<String, List<Pair<String, Long>>> {
        val sums = HashMap<String, HashMap<String, Long>>()
        for (r in records) {
            val v = signed(r) ?: continue
            sums.getOrPut(groupOf(r, groups)) { HashMap() }.merge(r.payFrom ?: UNKNOWN_FROM, v) { a, b -> a + b }
        }
        return (PayGroups.ALL + UNGROUPED).filter { it in sums }.associateWith { g ->
            sums.getValue(g).entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key }).map { it.key to it.value }
        }
    }

    /** 지출 합계에서 뺀 것 */
    data class Excluded(
        /** 충전·출금·입금 종류별 합계 (있는 것만, 충전·출금·입금 순) */
        val account: Map<String, Long>,
        /** 형식을 모르는 알림 건수 (금액이 틀릴 수 있어 합계에 넣지 않고 확인이 필요함) */
        val unknown: Int,
    ) {
        val isEmpty: Boolean get() = account.isEmpty() && unknown == 0
    }

    fun excluded(records: List<PaymentRecord>): Excluded {
        val sums = HashMap<String, Long>()
        var unknown = 0
        for (r in records) {
            when (r.type) {
                in RecordType.ACCOUNT -> sums.merge(r.type, r.amount ?: 0) { a, b -> a + b }
                RecordType.UNKNOWN -> unknown++
            }
        }
        val order = listOf(RecordType.CHARGE, RecordType.WITHDRAW, RecordType.DEPOSIT)
        return Excluded(order.filter { it in sums }.associateWith { sums.getValue(it) }, unknown)
    }
}
