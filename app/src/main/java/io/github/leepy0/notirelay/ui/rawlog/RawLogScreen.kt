package io.github.leepy0.notirelay.ui.rawlog

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.core.Verdict
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.LogRow
import io.github.leepy0.notirelay.ui.TabScaffold
import io.github.leepy0.notirelay.ui.components.AppIcon
import io.github.leepy0.notirelay.ui.components.EmptyState
import io.github.leepy0.notirelay.ui.components.ErrorCard
import io.github.leepy0.notirelay.ui.components.LoadingState
import io.github.leepy0.notirelay.ui.components.SectionCard
import io.github.leepy0.notirelay.ui.components.UiState
import io.github.leepy0.notirelay.ui.components.dbState
import io.github.leepy0.notirelay.ui.dayClock
import io.github.leepy0.notirelay.ui.sourceLabels

private data class LogData(val rows: List<LogRow>, val labels: Map<String, String>)

/** 판정 필터 (null은 전체) */
private val FILTERS: List<Pair<Verdict?, String>> =
    listOf<Pair<Verdict?, String>>(null to "전체") + Verdict.entries.map { it to it.label }

/**
 * 원본 로그: 금액이 들어 있던 알림을 받은 그대로 보여 주고, 왜 저장했는지 버렸는지를 함께 적는다.
 * 파서를 고치거나 수집 대상을 늘릴 때 보는 화면이다. 90일 지나면 지운다
 */
@Composable
fun RawLogScreen(onOpenSettings: () -> Unit) {
    var filterName by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = filterName?.let(Verdict::valueOf)
    val state = dbState(filterName) { db: Db -> LogData(db.logs(filter), sourceLabels(db.targets())) }

    TabScaffold("원본 로그", onOpenSettings) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FILTERS.forEach { (verdict, label) ->
                    FilterChip(selected = filter == verdict, onClick = { filterName = verdict?.name }, label = { Text(label) })
                }
            }

            when (val s = state) {
                UiState.Loading -> LoadingState()
                UiState.Empty -> Unit
                is UiState.Error -> ErrorCard(
                    title = "로그를 읽지 못했습니다",
                    body = "폰 안의 저장소를 여는 중 문제가 생겼습니다 (${s.message}).",
                    actionLabel = "다시 시도",
                    onAction = { Db.refresh() },
                    modifier = Modifier.padding(16.dp),
                )
                is UiState.Content -> when {
                    s.data.rows.isEmpty() && filter == null -> EmptyState(
                        icon = R.drawable.ic_log,
                        title = "아직 받은 알림이 없습니다",
                        body = "금액이 들어 있는 알림을 받으면 원문과 판정 결과가 여기에 쌓입니다. 금액이 없는 알림과 개인 대화는 남기지 않습니다.",
                    )
                    s.data.rows.isEmpty() -> EmptyState(
                        icon = R.drawable.ic_log,
                        title = "이 판정의 로그가 없습니다",
                        body = "다른 판정이나 전체를 골라 보세요.",
                        actionLabel = "전체 보기",
                        onAction = { filterName = null },
                    )
                    else -> LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(s.data.rows, key = { it.id }) { row ->
                            LogItem(row, s.data.labels[row.pkg] ?: row.pkg)
                        }
                    }
                }
            }
        }
    }
}

/** 로그 한 건. 누르면 원문 전체, 판정 이유, 파싱 결과가 펼쳐진다 */
@Composable
private fun LogItem(row: LogRow, appLabel: String) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var open by rememberSaveable(row.id) { mutableStateOf(false) }
    val bodyText = row.body.ifEmpty { "본문은 저장하지 않았습니다 (목록에 없는 발신자)." }

    SectionCard {
        Column(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VerdictBadge(row.verdict)
                Text(
                    appLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(dayClock(row.receivedAt), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                AppIcon(
                    if (open) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down,
                    tint = scheme.onSurfaceVariant,
                    size = 20.dp,
                    contentDescription = if (open) "접기" else "펼치기",
                )
            }
            if (row.title.isNotBlank()) {
                Text(row.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            }
            if (!open) {
                Text(
                    bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (open) {
            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Field("원문", bodyText, mono = true)
                Field("판정 이유", "${row.verdict.label} · ${row.reason}")
                if (row.recordJson != null) Field("파싱 결과", row.recordJson, mono = true)
                Field("앱", row.pkg, mono = true)
                if (row.extras.isNotBlank()) Field("알림 부가 정보", row.extras, mono = true)
                if (row.body.isNotEmpty()) {
                    OutlinedButton(onClick = { copy(ctx, row) }) {
                        AppIcon(R.drawable.ic_copy, size = 20.dp)
                        Text("원문 복사", modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

/** 판정 표시: 색에 기대지 않고 아이콘과 글자로 알린다 */
@Composable
private fun VerdictBadge(verdict: Verdict) {
    val scheme = MaterialTheme.colorScheme
    val (icon, tint) = when (verdict) {
        Verdict.SAVE -> R.drawable.ic_check_circle to scheme.primary
        Verdict.DROP -> R.drawable.ic_x_circle to scheme.onSurfaceVariant
        Verdict.CANDIDATE -> R.drawable.ic_flag to scheme.onSurface
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        AppIcon(icon, tint = tint, size = 20.dp)
        Text(verdict.label, style = MaterialTheme.typography.labelLarge, color = tint)
    }
}

@Composable
private fun Field(label: String, value: String, mono: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = if (mono) FontFamily.Monospace else null,
            )
        }
    }
}

/** 원문을 클립보드로. 복사했다는 안내는 시스템이 화면 아래에 띄운다 */
private fun copy(ctx: Context, row: LogRow) {
    val text = "[${row.pkg}] ${row.title}\n${row.body}"
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("NotiRelay 원문", text))
}
