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
