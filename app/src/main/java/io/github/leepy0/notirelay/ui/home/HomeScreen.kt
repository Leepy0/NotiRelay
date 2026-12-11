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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.core.RecordType
import io.github.leepy0.notirelay.core.Times
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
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
import io.github.leepy0.notirelay.ui.components.rememberRefreshTick
import io.github.leepy0.notirelay.ui.theme.LocalExtraColors

/** 홈에 보이는 DB 값 */
private data class HomeData(
    /** 오늘 받은 기록의 종류별 건수 */
    val today: Map<String, Int>,
    /** 아직 Drive에 올리지 않은 기록 수 */
    val pending: Int,
)

/**
 * 홈: 수집이 지금 돌아가고 있는지를 한눈에 보여 준다.
 * 항상 보이는 상태는 알림 접근, 마지막 수신 시각, 오늘 건수
 */
@Composable
fun HomeScreen(onOpenSettings: () -> Unit, onOpenRecords: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val prefs by Prefs.flow(ctx).collectAsStateWithLifecycle()
    val connected by RelayListenerService.connected.collectAsStateWithLifecycle()
    val tick = rememberRefreshTick()
    val access = remember(tick) { Access.notificationAccess(ctx) }
    val today = remember(tick) { Times.atSeoul(System.currentTimeMillis()).toLocalDate().toString() }
    val state = dbState(today) { db: Db -> HomeData(db.countsByType(today), db.pendingCount()) }

    TabScaffold("NotiRelay", onOpenSettings) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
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
                StatusRow(
                    icon = R.drawable.ic_cloud,
                    title = "Google Drive",
                    value = "다음 버전에서 연결합니다. 기록은 폰에 모아 둡니다",
                    ok = null,
                )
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
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tile("마지막 수신", ago(prefs.lastReceivedAt))
                        Tile("올리지 않은 기록", "${s.data.pending}건")
                    }
                    TodayCard(s.data.today, received = prefs.lastReceivedAt > 0, onOpenRecords = onOpenRecords)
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
