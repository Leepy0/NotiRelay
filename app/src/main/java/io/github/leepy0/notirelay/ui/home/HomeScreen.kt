package io.github.leepy0.notirelay.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.core.RecordType
import io.github.leepy0.notirelay.core.Spending
import io.github.leepy0.notirelay.core.Times
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.drive.Uploader
import io.github.leepy0.notirelay.notif.RelayListenerService
import io.github.leepy0.notirelay.system.Access
import io.github.leepy0.notirelay.ui.TabScaffold
import io.github.leepy0.notirelay.ui.ago
import io.github.leepy0.notirelay.ui.components.AppIcon
import io.github.leepy0.notirelay.ui.components.ErrorCard
import io.github.leepy0.notirelay.ui.components.LoadingState
import io.github.leepy0.notirelay.ui.components.RowDivider
import io.github.leepy0.notirelay.ui.components.SectionCard
import io.github.leepy0.notirelay.ui.components.SectionHeader
import io.github.leepy0.notirelay.ui.components.StatusRow
import io.github.leepy0.notirelay.ui.components.UiState
import io.github.leepy0.notirelay.ui.components.dbState
import io.github.leepy0.notirelay.ui.won
import io.github.leepy0.notirelay.ui.components.rememberDriveConnect
import io.github.leepy0.notirelay.ui.components.rememberRefreshTick
import io.github.leepy0.notirelay.ui.theme.LocalExtraColors

/** 홈에 보이는 DB 값 */
private data class HomeData(
    /** 오늘 받은 기록의 종류별 건수 */
    val today: Map<String, Int>,
    /** 아직 Drive에 올리지 않은 기록 수 */
    val pending: Int,
    /** 다시 올려야 하는 파일 수 (후보 로그 포함) */
    val dirty: Int,
    /** 이번 달 결제수단 분류별, 그 안에서 출금처별 지출 */
    val month: Map<String, List<Pair<String, Long>>>,
    /** 이번 달 지출 합계에서 뺀 것 (충전·출금·입금, 확인 필요) */
    val excluded: Spending.Excluded,
)

/**
 * 홈: 수집과 업로드가 지금 돌아가고 있는지를 한눈에 보여 준다.
 * 항상 보이는 상태는 알림 접근, Drive 연결, 마지막 수신·업로드 시각, 오늘 건수.
 * 주요 행동은 화면 아래의 버튼 하나 (연결 전에는 "Google Drive 연결", 연결 뒤에는 "지금 올리기")
 */
@Composable
fun HomeScreen(onOpenSettings: () -> Unit, onOpenRecords: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val prefs by Prefs.flow(ctx).collectAsStateWithLifecycle()
    val connected by RelayListenerService.connected.collectAsStateWithLifecycle()
    val uploading by Uploader.progress.collectAsStateWithLifecycle()
    val drive = rememberDriveConnect()
    val tick = rememberRefreshTick()
    val access = remember(tick) { Access.notificationAccess(ctx) }
    val today = remember(tick) { Times.atSeoul(System.currentTimeMillis()).toLocalDate().toString() }
    val state = dbState(today) { db: Db ->
        val monthStart = today.substring(0, 8) + "01"
        val monthRecords = db.recordsBetween(monthStart, today)
        HomeData(
            db.countsByType(today), db.pendingCount(), db.dirtyCount(),
            Spending.byGroupAndFrom(monthRecords, db.payGroups()),
            Spending.excluded(monthRecords),
        )
    }
    val data = (state as? UiState.Content)?.data

    TabScaffold("NotiRelay", onOpenSettings) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            ) {
                if (!access) {
                    ErrorCard(
                        title = "알림 접근이 꺼져 있습니다",
                        body = "결제 알림을 받을 수 없습니다. 설정에서 NotiRelay의 알림 접근을 켜 주세요. " +
                            "스위치가 잠겨 있으면 앱 정보 화면 오른쪽 위 메뉴에서 \"제한된 설정 허용\"을 먼저 누릅니다.",
                        actionLabel = "알림 접근 설정 열기",
                        onAction = { Access.openNotificationAccess(ctx) },
                        secondaryLabel = "앱 정보 열기",
                        onSecondary = { Access.openAppInfo(ctx) },
                    )
                }
                val driveError = drive.error
                if (driveError != null) {
                    ErrorCard(
                        title = "Google Drive에 연결하지 못했습니다",
                        body = driveError,
                        actionLabel = "다시 연결",
                        onAction = drive.start,
                        modifier = Modifier.padding(top = if (access) 0.dp else 8.dp),
                    )
                } else if (prefs.driveLinked && prefs.lastUploadError.isNotEmpty() && uploading == null) {
                    ErrorCard(
                        title = "업로드에 실패했습니다",
                        body = prefs.lastUploadError + "\n기록은 폰에 남아 있고 15분마다 다시 시도합니다 (마지막 시도 ${ago(prefs.lastUploadTriedAt)}).",
                        actionLabel = "다시 올리기",
                        onAction = { Uploader.runInApp(ctx) },
                        modifier = Modifier.padding(top = if (access) 0.dp else 8.dp),
                    )
                }

                SectionHeader("상태")
                SectionCard {
                    StatusRow(
                        icon = R.drawable.ic_bell,
                        title = "알림 접근",
                        value = when {
                            !access -> "꺼짐"
                            connected -> "켜짐 · 수신 중"
                            else -> "켜짐 · 연결을 기다리는 중"
                        },
                        ok = access,
                    )
                    RowDivider()
                    val progress = uploading
                    StatusRow(
                        icon = R.drawable.ic_cloud,
                        title = "Google Drive",
                        value = when {
                            !prefs.driveLinked -> "연결 안 됨 · 기록이 폰에만 있습니다"
                            progress != null && progress.total > 0 -> "올리는 중 (${progress.done + 1}/${progress.total})"
                            progress != null -> "올리는 중"
                            prefs.lastUploadError.isNotEmpty() -> "업로드 실패 · 다시 시도 대기 중"
                            data != null && data.pending > 0 -> "연결됨 · 올리지 않은 기록 ${data.pending}건"
                            else -> "연결됨 · 모두 올렸습니다"
                        },
                        ok = prefs.driveLinked && (progress != null || prefs.lastUploadError.isEmpty()),
                    )
                    // 주문 메일은 메일함을 연결해 한 번이라도 확인한 뒤부터 보여 준다
                    if (prefs.mailCheckedAt > 0) {
                        RowDivider()
                        StatusRow(
                            icon = R.drawable.ic_mail,
                            title = "주문 메일",
                            value = if (prefs.mailError.isEmpty()) "마지막 확인 ${ago(prefs.mailCheckedAt)}" else "확인 실패 · 설정에서 이유를 볼 수 있습니다",
                            ok = prefs.mailError.isEmpty(),
                        )
                    }
                }

                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tile("마지막 수신", ago(prefs.lastReceivedAt))
                    Tile("마지막 업로드", ago(prefs.lastUploadAt))
                }

                when (val s = state) {
                    UiState.Loading -> LoadingState(Modifier.heightIn(min = 160.dp))
                    is UiState.Error -> {
                        SectionHeader("오늘 기록")
                        ErrorCard(
                            title = "기록을 읽지 못했습니다",
                            body = "폰 안의 저장소를 여는 중 문제가 생겼습니다 (${s.message}). 앱을 다시 열어 주세요.",
                            actionLabel = "다시 시도",
                            onAction = { Db.refresh() },
                        )
                    }
                    UiState.Empty -> Unit
                    is UiState.Content -> {
                        TodayCard(s.data.today, received = prefs.lastReceivedAt > 0, onOpenRecords = onOpenRecords)
                        if (s.data.month.isNotEmpty() || !s.data.excluded.isEmpty) {
                            MonthCard(today.substring(5, 7).trimStart('0'), s.data.month, s.data.excluded)
                        }
                    }
                }
            }

            // 주요 행동: 엄지가 닿는 화면 아래에 하나만 둔다
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                val progress = uploading
                if (progress != null && progress.total > 0) {
                    LinearProgressIndicator(
                        progress = { progress.done.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                }
                if (prefs.driveLinked) {
                    Button(
                        onClick = { Uploader.runInApp(ctx) },
                        enabled = progress == null && (data?.dirty ?: 0) > 0,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        AppIcon(R.drawable.ic_upload, size = 20.dp)
                        Text(
                            when {
                                progress != null -> "올리는 중"
                                (data?.dirty ?: 0) > 0 -> "지금 올리기"
                                else -> "올릴 기록이 없습니다"
                            },
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                } else {
                    Button(
                        onClick = drive.start,
                        enabled = !drive.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        AppIcon(R.drawable.ic_cloud, size = 20.dp)
                        Text(if (drive.busy) "연결하는 중" else "Google Drive 연결", modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

/** 핵심 수치 타일: 값은 크게, 이름은 작고 옅게 */
@Composable
private fun RowScope.Tile(label: String, value: String) {
    SectionCard(Modifier.weight(1f)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TodayCard(counts: Map<String, Int>, received: Boolean, onOpenRecords: () -> Unit) {
    val total = counts.values.sum()
    SectionHeader("오늘 기록", sub = if (total > 0) "모두 ${total}건" else null)
    SectionCard {
        if (total == 0) {
            Text(
                if (received) "오늘은 아직 받은 결제 알림이 없습니다."
                else "아직 받은 결제 알림이 없습니다. 결제 알림이 오면 여기에 건수가 표시됩니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CountCell("승인", counts[RecordType.APPROVAL] ?: 0)
                CountCell("취소", counts[RecordType.CANCEL] ?: 0)
                CountCell("자동결제", counts[RecordType.AUTOPAY] ?: 0)
                // 계좌 입출금은 있는 날만 칸을 보인다 (좁은 화면에서 칸이 너무 작아지지 않게)
                val account = RecordType.ACCOUNT.sumOf { counts[it] ?: 0 }
                if (account > 0) CountCell("입출금", account)
                CountCell("unknown", counts[RecordType.UNKNOWN] ?: 0, warn = true)
            }
        }
        RowDivider()
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpenRecords).heightIn(min = 48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("기록 보기", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            AppIcon(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 이번 달 지출: 결제수단 분류별 합계와 그 안의 출금처별 합계 (승인·자동결제에서 취소를 뺀 값).
 * 충전·출금·입금과 형식을 모르는 알림은 합계에 넣지 않고 아래에 따로 보인다 (두 번 세지 않게)
 */
@Composable
private fun MonthCard(month: String, sums: Map<String, List<Pair<String, Long>>>, excluded: Spending.Excluded) {
    val scheme = MaterialTheme.colorScheme
    SectionHeader("${month}월 분류별 지출", sub = "모두 ${won(sums.values.sumOf { list -> list.sumOf { it.second } })}")
    SectionCard {
        Column(Modifier.padding(vertical = 4.dp)) {
            sums.entries.forEachIndexed { i, (g, froms) ->
                if (i > 0) RowDivider()
                AmountRow(g, froms.sumOf { it.second }, strong = true, muted = g == Spending.UNGROUPED)
                // 출금처별: 한 단계 들여 쓰고 보조 글자색
                froms.forEach { (from, sum) -> AmountRow(from, sum, indent = true) }
            }
            if (!excluded.isEmpty) {
                RowDivider()
                Text(
                    "지출 합계에 넣지 않은 것",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                )
                excluded.account.forEach { (type, sum) -> AmountRow(type, sum, indent = true) }
                if (excluded.unknown > 0) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 32.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppIcon(R.drawable.ic_alert, size = 16.dp, tint = scheme.onSurfaceVariant)
                        Text("확인 필요", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text("${excluded.unknown}건", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 이름과 금액 한 줄. strong은 분류 합계, indent는 그 아래 출금처·항목 */
@Composable
private fun AmountRow(label: String, amount: Long, strong: Boolean = false, indent: Boolean = false, muted: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val style = if (strong) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium
    val color = if (indent || muted) scheme.onSurfaceVariant else scheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (strong) 48.dp else 40.dp).padding(start = if (indent) 32.dp else 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = style, color = color, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(won(amount), style = style, color = color, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** 종류별 건수 한 칸. unknown은 건수가 있을 때만 경고 배경과 아이콘으로 알린다 (형식을 모르는 알림이라 확인이 필요하다) */
@Composable
private fun RowScope.CountCell(label: String, count: Int, warn: Boolean = false) {
    val extra = LocalExtraColors.current
    val flagged = warn && count > 0
    Surface(
        modifier = Modifier.weight(1f),
        shape = MaterialTheme.shapes.small,
        color = if (flagged) extra.warnContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = if (flagged) extra.onWarnContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$count", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (flagged) AppIcon(R.drawable.ic_alert, size = 16.dp)
            }
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = if (flagged) extra.onWarnContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
