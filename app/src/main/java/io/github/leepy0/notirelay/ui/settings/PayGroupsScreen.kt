package io.github.leepy0.notirelay.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.InputChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.core.PayGroups
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.drive.Uploader
import io.github.leepy0.notirelay.ui.SubScaffold
import io.github.leepy0.notirelay.ui.components.AppIcon
import io.github.leepy0.notirelay.ui.components.EmptyState
import io.github.leepy0.notirelay.ui.components.ErrorCard
import io.github.leepy0.notirelay.ui.components.LoadingState
import io.github.leepy0.notirelay.ui.components.RowDivider
import io.github.leepy0.notirelay.ui.components.SectionCard
import io.github.leepy0.notirelay.ui.components.SectionHeader
import io.github.leepy0.notirelay.ui.components.StatusRow
import io.github.leepy0.notirelay.ui.components.UiState
import io.github.leepy0.notirelay.ui.components.dbState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 분류 화면에 보이는 값 */
private data class PayGroupData(
    /** 출금처와 건수, 많은 순 */
    val froms: List<Pair<String, Int>>,
    val groups: Map<String, String>,
    /** 분류별 자동 분류 키워드 */
    val keywords: Map<String, List<String>> = emptyMap(),
)

/** 설정의 요약 한 줄: 분류한 출금처 수. 누르면 분류 화면으로 들어간다 */
@Composable
fun PayGroupSummary(onOpen: () -> Unit) {
    val state = dbState { db: Db -> PayGroupData(db.payFroms(), db.payGroups()) }
    SectionHeader("결제수단 분류")
    SectionCard {
        StatusRow(
            icon = R.drawable.ic_card,
            title = "카드·계좌 분류",
            value = when (val s = state) {
                UiState.Loading, UiState.Empty -> "불러오는 중"
                is UiState.Error -> "목록을 읽지 못했습니다"
                is UiState.Content -> {
                    val total = s.data.froms.size
                    val left = s.data.froms.count { it.first !in s.data.groups }
                    when {
                        total == 0 -> "아직 출금처가 나온 기록이 없습니다"
                        left > 0 -> "${total}곳 중 ${left}곳 미분류"
                        else -> "${total}곳 모두 분류함"
                    }
                }
            },
            ok = if (state is UiState.Error) false else null,
            modifier = Modifier.clickable(onClick = onOpen),
            trailing = { AppIcon(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp)) },
        )
    }
}

/**
 * 결제수단 분류: 기록에 나온 출금처(카드사·은행 + 끝자리)마다 개인·생활비·특수 중 하나를 고른다.
 * 고르는 즉시 저장하고 Drive meta/pay_groups.json에 올린다. 고른 것을 다시 누르면 미분류로 돌아간다
 */
@Composable
fun PayGroupsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    // 누르는 즉시 바뀌어 보이게 하고 DB에는 뒤에서 쓴다 (빈 문자열 = 미분류로 바꾸는 중)
    val pending = remember { mutableStateMapOf<String, String>() }
    val state = dbState { db: Db -> PayGroupData(db.payFroms(), db.payGroups(), db.payKeywords()) }
    // 키워드를 더할 분류 (null이면 대화상자 닫힘)
    var addTo by rememberSaveable { mutableStateOf<String?>(null) }

    val saveKeywords: (Map<String, List<String>>) -> Unit = { kw ->
        scope.launch(Dispatchers.IO) {
            runCatching { Db.get(ctx).setPayKeywords(kw) }
            if (Prefs.get(ctx).driveLinked) runCatching { Uploader.now(ctx) }
        }
    }

    val pick: (String, String?) -> Unit = { from, group ->
        pending[from] = group.orEmpty()
        scope.launch(Dispatchers.IO) {
            runCatching { Db.get(ctx).setPayGroup(from, group) }
            if (Prefs.get(ctx).driveLinked) runCatching { Uploader.now(ctx) }
        }
    }

    SubScaffold("결제수단 분류", onBack) { inner ->
        when (val s = state) {
            UiState.Loading -> LoadingState(Modifier.padding(inner))
            is UiState.Error -> ErrorCard(
                title = "목록을 읽지 못했습니다",
                body = "폰 안의 저장소를 여는 중 문제가 생겼습니다 (${s.message}).",
                actionLabel = "다시 시도",
                onAction = { Db.refresh() },
                modifier = Modifier.padding(inner).padding(16.dp),
            )
            UiState.Empty -> Unit
            is UiState.Content -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            ) {
                KeywordSection(
                    keywords = s.data.keywords,
                    onAdd = { addTo = it },
                    onRemove = { group, word ->
                        saveKeywords(s.data.keywords + (group to s.data.keywords[group].orEmpty().minus(word)))
                    },
                )
                if (s.data.froms.isEmpty()) {
                    SectionHeader("카드·계좌")
                    EmptyState(
                        icon = R.drawable.ic_card,
                        title = "아직 분류할 카드·계좌가 없습니다",
                        body = "삼성카드 알림이나 쿠팡 주문 메일처럼 출금처가 적힌 기록이 들어오면 여기에 나옵니다.",
                    )
                } else {
                    SectionHeader(
                        "카드·계좌",
                        sub = "출금처마다 개인, 생활비, 특수 중 하나를 고릅니다. 고른 것을 다시 누르면 미분류로 돌아갑니다.",
                    )
                    SectionCard {
                        s.data.froms.forEachIndexed { i, (from, count) ->
                            if (i > 0) RowDivider()
                            val saved = s.data.groups[from]
                            val current = pending[from]?.let { it.ifEmpty { null } } ?: if (pending.containsKey(from)) null else saved
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(from, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                Text(
                                    (if (count > 0) "기록 ${count}건" else "기록 없음") + " · " + (current ?: "미분류"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                    PayGroups.ALL.forEachIndexed { j, group ->
                                        SegmentedButton(
                                            selected = current == group,
                                            onClick = { pick(from, if (current == group) null else group) },
                                            shape = SegmentedButtonDefaults.itemShape(j, PayGroups.ALL.size),
                                        ) { Text(group) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    addTo?.let { group ->
        val current = (state as? UiState.Content)?.data?.keywords.orEmpty()
        AddKeywordDialog(
            group = group,
            existing = current[group].orEmpty(),
            onDismiss = { addTo = null },
            onAdd = { word ->
                addTo = null
                saveKeywords(current + (group to (current[group].orEmpty() + word).distinct()))
            },
        )
    }
}

/**
 * 자동 분류 키워드: 출금처 이름에 키워드가 들어 있으면 그 분류로 넣는다 (예: "용돈" → 개인).
 * 직접 고른 분류는 바꾸지 않는다. 칩을 누르면 키워드를 지운다
 */
@Composable
private fun KeywordSection(
    keywords: Map<String, List<String>>,
    onAdd: (String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    SectionHeader(
        "자동 분류 키워드",
        sub = "카드·계좌 이름에 키워드가 들어 있으면 그 분류로 넣습니다. 직접 고른 분류는 바꾸지 않습니다. 키워드를 누르면 지웁니다.",
    )
    SectionCard {
        PayGroups.ALL.forEachIndexed { i, group ->
            if (i > 0) RowDivider()
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(group, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onAdd(group) }) { Text("키워드 추가") }
                }
                val words = keywords[group].orEmpty()
                if (words.isEmpty()) {
                    Text("키워드 없음", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        words.forEach { word ->
                            InputChip(
                                selected = false,
                                onClick = { onRemove(group, word) },
                                label = { Text(word) },
                                trailingIcon = { AppIcon(R.drawable.ic_x_circle, size = 18.dp, contentDescription = "$word 지우기") },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 키워드 한 개 입력. 같은 분류에 이미 있거나 비었으면 추가 버튼이 꺼진다 */
@Composable
private fun AddKeywordDialog(group: String, existing: List<String>, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val clean = PayGroups.cleanKeyword(text)
    val duplicate = clean != null && clean in existing
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$group 키워드 추가") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(PayGroups.KEYWORD_MAX) },
                label = { Text("키워드") },
                supportingText = {
                    Text(if (duplicate) "이미 있는 키워드입니다." else "카드·계좌 이름의 일부를 적습니다. 예: 용돈, 내 카드")
                },
                isError = duplicate,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = clean != null && !duplicate, onClick = { clean?.let(onAdd) }) { Text("추가") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
