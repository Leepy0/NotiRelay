@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.leepy0.notirelay.ui.records

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.core.RecordType
import io.github.leepy0.notirelay.core.Spending
import io.github.leepy0.notirelay.core.Times
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.OrderRow
import io.github.leepy0.notirelay.data.RecordRow
import io.github.leepy0.notirelay.ui.TabScaffold
import io.github.leepy0.notirelay.ui.clockOf
import io.github.leepy0.notirelay.ui.components.AppIcon
import io.github.leepy0.notirelay.ui.components.EmptyState
import io.github.leepy0.notirelay.ui.components.ErrorCard
import io.github.leepy0.notirelay.ui.components.LoadingState
import io.github.leepy0.notirelay.ui.components.SectionCard
import io.github.leepy0.notirelay.ui.components.UiState
import io.github.leepy0.notirelay.ui.components.dbState
import io.github.leepy0.notirelay.ui.components.rememberRefreshTick
import io.github.leepy0.notirelay.ui.dayLabel
import io.github.leepy0.notirelay.ui.sourceLabels
import io.github.leepy0.notirelay.ui.theme.LocalExtraColors
import io.github.leepy0.notirelay.ui.won
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private data class RecordsData(
    val rows: List<RecordRow>,
    /** 주문 메일에서 읽은 그날의 품목 */
    val orders: List<OrderRow>,
    val labels: Map<String, String>,
    /** 결제수단 분류 (출금처 → 개인·생활비·특수) */
    val groups: Map<String, String>,
)

/** 필터 값: 주문 품목만 보기 */
private const val ORDERS = "order"

/** 출금·입금·충전을 함께 보는 필터 */
private const val ACCOUNT = "account"

private val ORDER_SOURCES = mapOf("coupang" to "쿠팡", "ssg" to "SSG.COM", "naverpay" to "네이버페이")

/** 종류 필터 (null은 전체) */
private val FILTERS: List<Pair<String?, String>> = listOf(
    null to "전체",
    RecordType.APPROVAL to "승인",
    RecordType.CANCEL to "취소",
    RecordType.AUTOPAY to "자동결제",
    ACCOUNT to "입출금",
    RecordType.UNKNOWN to "unknown",
    ORDERS to "주문 품목",
)

/** 기록 종류가 필터에 맞는지 */
private fun matches(filter: String?, type: String): Boolean = when (filter) {
    null -> true
    ACCOUNT -> type in RecordType.ACCOUNT
    else -> type == filter
}

/** 기록: 날짜별로 저장된 결제 기록을 본다. 날짜는 알림을 받은 날(Drive 파일 날짜와 같다) */
@Composable
fun RecordsScreen(onOpenSettings: () -> Unit) {
    val tick = rememberRefreshTick(60_000)
    val today = remember(tick) { Times.atSeoul(System.currentTimeMillis()).toLocalDate() }
    var dayText by rememberSaveable { mutableStateOf(today.toString()) }
    val day = remember(dayText) { LocalDate.parse(dayText) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    // 결제수단 분류 필터 (개인·생활비·특수·미분류, null은 전체)
    var group by rememberSaveable { mutableStateOf<String?>(null) }
    var pickDate by remember { mutableStateOf(false) }

    val state = dbState(dayText) { db: Db -> RecordsData(db.records(dayText), db.orders(dayText), sourceLabels(db.targets()), db.payGroups()) }

    TabScaffold("기록", onOpenSettings) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            DateBar(
                day = day,
                isToday = day == today,
                onPrev = { dayText = day.minusDays(1).toString() },
                onNext = { dayText = day.plusDays(1).toString() },
                onPick = { pickDate = true },
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FILTERS.forEach { (type, label) ->
                    FilterChip(selected = filter == type, onClick = { filter = type }, label = { Text(label) })
                }
            }

            when (val s = state) {
                UiState.Loading -> LoadingState()
                UiState.Empty -> Unit
                is UiState.Error -> ErrorCard(
                    title = "기록을 읽지 못했습니다",
                    body = "폰 안의 저장소를 여는 중 문제가 생겼습니다 (${s.message}).",
                    actionLabel = "다시 시도",
                    onAction = { Db.refresh() },
                    modifier = Modifier.padding(16.dp),
                )
                is UiState.Content -> {
                    val sums = Spending.byGroup(s.data.rows.map { it.record }, s.data.groups)
                    val rows = if (filter == ORDERS) emptyList() else s.data.rows.filter {
                        matches(filter, it.record.type) &&
                            (group == null || (Spending.signed(it.record) != null && Spending.groupOf(it.record, s.data.groups) == group))
                    }
                    val orders = if ((filter == null && group == null) || filter == ORDERS) s.data.orders else emptyList()
                    when {
                        s.data.rows.isEmpty() && s.data.orders.isEmpty() -> EmptyState(
                            icon = R.drawable.ic_receipt,
                            title = "이 날 받은 결제 알림이 없습니다",
                            body = "결제 알림이 오면 받은 날짜에 기록됩니다. 다른 날짜는 위의 화살표나 날짜를 눌러 볼 수 있습니다.",
                            actionLabel = if (day == today) null else "오늘로 가기",
                            onAction = { dayText = today.toString() },
                        )
                        rows.isEmpty() && orders.isEmpty() -> EmptyState(
                            icon = R.drawable.ic_receipt,
                            title = "이 종류의 기록이 없습니다",
                            body = "이 날 기록은 결제 ${s.data.rows.size}건, 주문 품목 ${s.data.orders.size}건입니다.",
                            actionLabel = "전체 보기",
                            onAction = {
                                filter = null
                                group = null
                            },
                        )
                        else -> LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val excluded = Spending.excluded(s.data.rows.map { it.record })
                            if ((sums.isNotEmpty() || !excluded.isEmpty) && filter != ORDERS) {
                                item(key = "groups") {
                                    GroupTotals(sums, excluded, selected = group, onSelect = { group = if (group == it) null else it })
                                }
                            }
                            if (rows.isNotEmpty()) {
                                item(key = "summary") {
                                    val waiting = rows.count { !it.uploaded }
                                    ListCaption(if (waiting > 0) "결제 ${rows.size}건 · 올리지 않은 기록 ${waiting}건" else "결제 ${rows.size}건")
                                }
                                items(rows, key = { "r${it.id}" }) { row ->
                                    RecordItem(
                                        row,
                                        // 같은 결제를 알린 다른 앱이 있으면 함께 적는다 (예: 토스 + 네이버페이)
                                        (listOf(row.record.src) + row.record.alsoSrc.orEmpty()).joinToString(" + ") { s.data.labels[it] ?: it },
                                        s.data.groups,
                                    )
                                }
                            }
                            if (orders.isNotEmpty()) {
                                item(key = "orders") { ListCaption("주문 품목 ${orders.size}건 · 주문 메일에서 읽음") }
                                items(orders, key = { "o${it.id}" }) { row -> OrderItem(row, s.data.groups) }
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickDate) {
        // 달력은 UTC 자정 기준 밀리초로 날짜를 주고받는다
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                private val last = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= last
                override fun isSelectableYear(year: Int) = year <= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { dayText = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }
                    pickDate = false
                }) { Text("이 날짜 보기") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("취소") } },
        ) { DatePicker(state = picker) }
    }
}

@Composable
private fun ListCaption(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp),
    )
}

/** 주문 메일에서 읽은 품목 한 줄 */
@Composable
private fun OrderItem(row: OrderRow, groups: Map<String, String>) {
    val r = row.record
    val scheme = MaterialTheme.colorScheme
    val sub = listOfNotNull(
        ORDER_SOURCES[r.src] ?: r.src,
        r.qty?.let { "수량 $it" },
        r.seller ?: r.merchant,
        r.payMethod,
        r.payFrom?.let { groups[it] },
    ).joinToString(" · ")
    SectionCard {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(R.drawable.ic_mail, tint = scheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    r.item ?: r.merchant ?: "상품명 없음",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(sub, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val amount = r.amount
                val total = r.orderTotal
                Text(
                    when {
                        amount != null -> won(amount)
                        total != null -> "주문 ${won(total)}"
                        else -> "금액 없음"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(clockOf(r.at, row.sentAt), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

/** 날짜 이동 줄: 이전 날, 날짜(누르면 달력), 다음 날. 오늘 이후로는 갈 수 없다 */
@Composable
private fun DateBar(day: LocalDate, isToday: Boolean, onPrev: () -> Unit, onNext: () -> Unit, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrev) { AppIcon(R.drawable.ic_chevron_left, contentDescription = "이전 날") }
        TextButton(onClick = onPick, modifier = Modifier.weight(1f)) {
            AppIcon(R.drawable.ic_calendar, size = 20.dp)
            Text(
                if (isToday) "${dayLabel(day)} · 오늘" else dayLabel(day),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        IconButton(onClick = onNext, enabled = !isToday) { AppIcon(R.drawable.ic_chevron_right, contentDescription = "다음 날") }
    }
}

/**
 * 그날 지출의 결제수단 분류별 합계 (승인·자동결제에서 취소를 뺀 값, 입출금·충전 제외).
 * 누르면 그 분류의 결제만 본다. 분류는 설정 > 결제수단 분류에서 출금처마다 고른다
 */
@Composable
private fun GroupTotals(sums: Map<String, Long>, excluded: Spending.Excluded, selected: String?, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (sums.isNotEmpty()) {
            ListCaption("분류별 지출 · 눌러서 그 분류만 보기")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sums.forEach { (g, sum) ->
                    FilterChip(selected = selected == g, onClick = { onSelect(g) }, label = { Text("$g ${won(sum)}") })
                }
            }
        }
        // 충전·입출금과 형식을 모르는 알림은 지출 합계에 넣지 않았다는 것을 밝힌다
        if (!excluded.isEmpty) {
            val parts = excluded.account.map { (type, sum) -> "$type ${won(sum)}" } +
                listOfNotNull(if (excluded.unknown > 0) "확인 필요 ${excluded.unknown}건" else null)
            ListCaption("합계에서 뺀 것: " + parts.joinToString(" · "))
        }
    }
}

/** 기록 한 건. unknown은 경고 배경과 아이콘으로 구분하고, 누르면 원문을 보여 준다 */
@Composable
private fun RecordItem(row: RecordRow, srcLabel: String, groups: Map<String, String>) {
    val r = row.record
    val unknown = r.type == RecordType.UNKNOWN
    val extra = LocalExtraColors.current
    val scheme = MaterialTheme.colorScheme
    var open by rememberSaveable(row.id) { mutableStateOf(false) }

    val icon = when (r.type) {
        RecordType.APPROVAL -> R.drawable.ic_card
        RecordType.CANCEL -> R.drawable.ic_undo
        RecordType.AUTOPAY -> R.drawable.ic_repeat
        in RecordType.ACCOUNT -> R.drawable.ic_receipt
        else -> R.drawable.ic_alert
    }
    val sub = listOfNotNull(
        r.type,
        srcLabel,
        r.payFrom ?: r.cardLast4,
        r.payFrom?.let { groups[it] },
        r.installment?.let { if (it == 0) "일시불" else "${it}개월" },
        r.origDate?.let { if (r.type == RecordType.CANCEL) "원거래 $it" else "접수 $it" },
    ).joinToString(" · ")

    SectionCard(color = if (unknown) extra.warnContainer else scheme.surfaceContainerLowest) {
        val content = if (unknown) extra.onWarnContainer else scheme.onSurface
        val subColor = if (unknown) extra.onWarnContainer else scheme.onSurfaceVariant
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (unknown) Modifier.clickable { open = !open } else Modifier)
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(icon, tint = subColor)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    r.merchant ?: if (unknown) "형식을 모르는 알림" else srcLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(sub, style = MaterialTheme.typography.bodySmall, color = subColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    r.amount?.let {
                        when (r.type) {
                            RecordType.CANCEL -> "-${won(it)}"
                            RecordType.DEPOSIT -> "+${won(it)}"
                            else -> won(it)
                        }
                    } ?: "금액 없음",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                )
                Text(clockOf(r.at, row.receivedAt), style = MaterialTheme.typography.bodySmall, color = subColor)
            }
            if (unknown) {
                AppIcon(
                    if (open) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down,
                    tint = subColor,
                    contentDescription = if (open) "원문 접기" else "원문 펼치기",
                )
            }
        }
        if (unknown && open) {
            SelectionContainer {
                Text(
                    r.raw ?: "원문이 저장되지 않았습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = content,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                )
            }
        }
    }
}
