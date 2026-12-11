@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.leepy0.notirelay.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.core.Target
import io.github.leepy0.notirelay.core.TargetKind
import io.github.leepy0.notirelay.data.Candidate
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.system.Access
import io.github.leepy0.notirelay.ui.SubScaffold
import io.github.leepy0.notirelay.ui.ago
import io.github.leepy0.notirelay.ui.components.AppIcon
import io.github.leepy0.notirelay.ui.components.ErrorCard
import io.github.leepy0.notirelay.ui.components.RowDivider
import io.github.leepy0.notirelay.ui.components.SectionCard
import io.github.leepy0.notirelay.ui.components.SectionHeader
import io.github.leepy0.notirelay.ui.components.StatusRow
import io.github.leepy0.notirelay.ui.components.UiState
import io.github.leepy0.notirelay.ui.components.dbState
import io.github.leepy0.notirelay.ui.components.rememberDriveConnect
import io.github.leepy0.notirelay.ui.components.rememberRefreshTick
import io.github.leepy0.notirelay.update.ApkInstaller
import io.github.leepy0.notirelay.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val prefs by Prefs.flow(ctx).collectAsStateWithLifecycle()
    // 수집 대상 목록은 길어서 따로 들어가는 화면으로 뺀다 (설정 화면은 한두 번 스크롤로 끝나게)
    var targets by rememberSaveable { mutableStateOf(false) }
    var payGroups by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = targets || payGroups) {
        targets = false
        payGroups = false
    }
    if (targets) {
        TargetsScreen(onBack = { targets = false })
        return
    }
    if (payGroups) {
        PayGroupsScreen(onBack = { payGroups = false })
        return
    }

    SubScaffold("설정", onBack) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            PermissionSection()
            MailSection()
            TargetSummary(onOpen = { targets = true })
            PayGroupSummary(onOpen = { payGroups = true })

            SectionHeader("앱")
            SectionCard {
                UpdateSection(checkedAt = prefs.updateCheckedAt)
                RowDivider()
                ThemeSection(current = prefs.theme, onPick = { mode -> Prefs.update(ctx) { it.copy(theme = mode) } })
            }
        }
    }
}

/** 계정과 권한: 지금 상태와 고치는 버튼을 한 줄에 둔다 */
@Composable
private fun PermissionSection() {
    val ctx = LocalContext.current.applicationContext
    val tick = rememberRefreshTick()
    val access = remember(tick) { Access.notificationAccess(ctx) }
    val battery = remember(tick) { Access.batteryExempt(ctx) }
    val prefs by Prefs.flow(ctx).collectAsStateWithLifecycle()
    val drive = rememberDriveConnect()

    SectionHeader("계정과 권한")
    SectionCard {
        StatusRow(
            icon = R.drawable.ic_bell,
            title = "알림 접근",
            value = if (access) "켜짐" else "꺼짐 · 결제 알림을 받을 수 없습니다",
            ok = access,
            trailing = { TextButton(onClick = { Access.openNotificationAccess(ctx) }) { Text(if (access) "설정" else "켜기") } },
        )
        if (!access) {
            Text(
                "스위치가 잠겨 있으면 앱 정보 화면 오른쪽 위 메뉴에서 \"제한된 설정 허용\"을 먼저 누릅니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 52.dp, end = 16.dp),
            )
            TextButton(onClick = { Access.openAppInfo(ctx) }, modifier = Modifier.padding(start = 40.dp)) { Text("앱 정보 열기") }
        }
        RowDivider()
        if (battery) {
            StatusRow(icon = R.drawable.ic_battery, title = "배터리 최적화 제외", value = "제외됨", ok = true)
        } else {
            StatusRow(
                icon = R.drawable.ic_battery,
                title = "배터리 최적화 제외",
                value = "제외 안 됨 · 화면이 꺼지면 수집이 멈출 수 있습니다",
                ok = false,
                trailing = { TextButton(onClick = { Access.requestBatteryExempt(ctx) }) { Text("제외하기") } },
            )
        }
        RowDivider()
        if (prefs.driveLinked) {
            StatusRow(
                icon = R.drawable.ic_cloud,
                title = "Google Drive",
                value = if (prefs.lastUploadAt > 0) "연결됨 · 마지막 업로드 ${ago(prefs.lastUploadAt)}" else "연결됨 · 아직 올린 기록이 없습니다",
                ok = true,
            )
        } else {
            StatusRow(
                icon = R.drawable.ic_cloud,
                title = "Google Drive",
                value = if (drive.busy) "연결하는 중" else "연결 안 됨 · 기록이 폰에만 있습니다",
                ok = if (drive.busy) null else false,
                trailing = { TextButton(onClick = drive.start, enabled = !drive.busy) { Text("연결") } },
            )
        }
        val driveError = drive.error
        if (driveError != null) {
            Text(
                driveError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 52.dp, end = 16.dp, bottom = 12.dp),
            )
        }
        Text(
            "내 드라이브의 NotiRelay 폴더에 날짜별 파일로 올립니다. 이 앱이 만든 파일만 읽고 쓸 수 있습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 52.dp, end = 16.dp, bottom = 12.dp),
        )
    }
}

/** 수집 대상 요약 한 줄: 누르면 목록 화면으로 들어간다 */
@Composable
private fun TargetSummary(onOpen: () -> Unit) {
    val state = dbState { db: Db ->
        val list = db.targets()
        Triple(list.count { it.enabled }, list.size, db.candidates(System.currentTimeMillis() - 30 * DAY_MS).size)
    }
    SectionHeader("수집 대상")
    SectionCard {
        StatusRow(
            icon = R.drawable.ic_flag,
            title = "수집 대상 관리",
            value = when (val s = state) {
                UiState.Loading, UiState.Empty -> "불러오는 중"
                is UiState.Error -> "목록을 읽지 못했습니다"
                is UiState.Content -> {
                    val (on, total, candidates) = s.data
                    "켜짐 ${on}곳 / 전체 ${total}곳" + if (candidates > 0) " · 추가 후보 ${candidates}곳" else ""
                }
            },
            ok = if (state is UiState.Error) false else null,
            modifier = Modifier.clickable(onClick = onOpen),
            trailing = { AppIcon(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp)) },
        )
    }
}

/** 수집 대상 화면: 종류별 목록, 추가 후보, 직접 추가 */
@Composable
private fun TargetsScreen(onBack: () -> Unit) {
    SubScaffold("수집 대상", onBack) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            TargetSection()
        }
    }
}

private data class TargetData(
    val targets: List<Target>,
    /** 출처별 최근 7일 기록 수 */
    val counts: Map<String, Int>,
    /** 목록에 없지만 결제 알림처럼 보인 카카오톡 발신자 (최근 30일) */
    val candidates: List<Candidate>,
)

private const val DAY_MS = 24L * 60 * 60_000

/** 수집 대상: 종류별로 묶어 켜고 끈다. 목록에 없는 곳은 직접 추가하거나 후보에서 고른다 */
@Composable
private fun TargetSection() {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var adding by rememberSaveable { mutableStateOf(false) }
    // 스위치는 누르는 즉시 바뀌어 보이게 하고, DB에는 뒤에서 쓴다
    val pendingSwitch = remember { mutableStateMapOf<String, Boolean>() }

    val state = dbState { db: Db ->
        val now = System.currentTimeMillis()
        TargetData(db.targets(), db.countsBySrc(now - 7 * DAY_MS), db.candidates(now - 30 * DAY_MS))
    }
    val write: (suspend (Db) -> Unit) -> Unit = { work ->
        scope.launch(Dispatchers.IO) { runCatching { work(Db.get(ctx)) } }
    }

    when (val s = state) {
        UiState.Loading -> {
            SectionHeader("수집 대상")
            SectionCard { LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(16.dp)) }
        }
        UiState.Empty -> Unit
        is UiState.Error -> {
            SectionHeader("수집 대상")
            ErrorCard(
                title = "수집 대상을 읽지 못했습니다",
                body = "폰 안의 저장소를 여는 중 문제가 생겼습니다 (${s.message}).",
                actionLabel = "다시 시도",
                onAction = { Db.refresh() },
            )
        }
        is UiState.Content -> {
            val data = s.data
            if (data.candidates.isNotEmpty()) {
                SectionHeader("추가 후보", sub = "목록에 없는 카카오톡 발신자가 결제 알림처럼 보이는 메시지를 보냈습니다. 본문은 저장하지 않았습니다.")
                SectionCard {
                    data.candidates.forEachIndexed { i, c ->
                        if (i > 0) RowDivider()
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(c.sender, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "최근 30일 ${c.count}건",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = {
                                write { it.addTarget(Target(TargetKind.KAKAO_SENDER, c.sender, c.sender)) }
                            }) { Text("수집 대상에 추가") }
                        }
                    }
                }
            }

            val groups = listOf(
                Triple(TargetKind.KAKAO_SENDER, "카카오톡 알림톡 발신자", "발신자 이름이 목록과 같을 때만 수집합니다."),
                Triple(TargetKind.APP, "앱", "금액이 들어 있는 알림을 수집합니다."),
                Triple(TargetKind.SMS_APP, "문자 앱", "[Web발신] 문자만 수집합니다."),
            )
            groups.forEach { (kind, title, sub) ->
                val list = data.targets.filter { it.kind == kind }
                if (list.isNotEmpty()) SectionHeader(title, sub = sub)
                if (list.isNotEmpty()) SectionCard {
                    list.forEachIndexed { i, t ->
                        if (i > 0) RowDivider()
                        val on = pendingSwitch[t.id] ?: t.enabled
                        val count = data.counts[t.srcValue] ?: 0
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(t.label, style = MaterialTheme.typography.bodyLarge)
                                val detail = listOfNotNull(
                                    t.key.takeIf { kind != TargetKind.KAKAO_SENDER },
                                    "최근 7일 ${count}건".takeIf { count > 0 },
                                ).joinToString(" · ")
                                if (detail.isNotEmpty()) {
                                    Text(
                                        detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Switch(
                                checked = on,
                                onCheckedChange = { next ->
                                    pendingSwitch[t.id] = next
                                    write { it.setTargetEnabled(t.id, next) }
                                },
                            )
                        }
                    }
                }
            }

            OutlinedButton(onClick = { adding = true }, modifier = Modifier.padding(top = 16.dp)) {
                AppIcon(R.drawable.ic_plus, size = 20.dp)
                Text("수집 대상 추가", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }

    if (adding) {
        AddTargetDialog(
            onDismiss = { adding = false },
            onAdd = { target ->
                adding = false
                pendingSwitch.remove(target.id)
                write { it.addTarget(target) }
            },
        )
    }
}

/** 수집 대상 추가: 앱은 패키지 이름, 카카오톡은 발신자 이름으로 구분한다 */
@Composable
private fun AddTargetDialog(onDismiss: () -> Unit, onAdd: (Target) -> Unit) {
    var kakao by rememberSaveable { mutableStateOf(false) }
    var key by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    val cleanKey = key.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("수집 대상 추가") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !kakao,
                        onClick = { kakao = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) { Text("앱") }
                    SegmentedButton(
                        selected = kakao,
                        onClick = { kakao = true },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) { Text("카카오톡 발신자") }
                }
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text(if (kakao) "발신자 이름" else "패키지 이름") },
                    supportingText = {
                        Text(
                            if (kakao) "카카오톡 알림 제목에 보이는 이름 그대로 적습니다."
                            else "원본 로그를 펼치면 \"앱\" 칸에 패키지 이름이 보입니다.",
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!kakao) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("화면에 보일 이름 (비워 두면 패키지 이름)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = cleanKey.isNotEmpty(),
                onClick = {
                    val kind = if (kakao) TargetKind.KAKAO_SENDER else TargetKind.APP
                    onAdd(Target(kind, cleanKey, if (kakao) cleanKey else label.trim().ifEmpty { cleanKey }))
                },
            ) { Text("추가") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

/** 버전, 새 버전 확인, 받기와 설치 */
@Composable
private fun UpdateSection(checkedAt: Long) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsStateWithLifecycle()
    val progress by ApkInstaller.progress.collectAsStateWithLifecycle()

    // 설정 화면을 열면 조용히 한 번 확인한다
    LaunchedEffect(Unit) { Updater.check(ctx, silent = true) }

    val status = when (val s = state) {
        Updater.State.Idle -> if (checkedAt > 0) "마지막 확인 ${ago(checkedAt)}" else "아직 확인하지 않았습니다"
        Updater.State.Checking -> "확인하는 중입니다"
        Updater.State.UpToDate -> "최신 버전입니다 · ${ago(checkedAt)} 확인"
        is Updater.State.Available -> "새 버전 ${s.remote.versionName}이 있습니다"
        is Updater.State.Failed -> s.message
    }

    Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("버전 ${Updater.installedVersionName(ctx)}", style = MaterialTheme.typography.bodyLarge)
                Text(
                    status,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state is Updater.State.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = { scope.launch { Updater.check(ctx, silent = false) } },
                enabled = state != Updater.State.Checking,
            ) { Text("업데이트 확인") }
        }

        val available = state as? Updater.State.Available
        if (available != null) {
            Column(Modifier.padding(end = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 이번 업데이트에서 바뀐 내용 (최근 것부터 5개)
                Updater.notesSince(ctx, available.remote).take(5).forEach { note ->
                    Text("· ${note.s}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when (val p = progress) {
                    null -> Button(onClick = { ApkInstaller.start(ctx, available.remote.versionName, available.remote.sha256) }) {
                        Text("받아서 설치")
                    }
                    is ApkInstaller.Progress.Downloading -> {
                        val f = p.fraction
                        if (f != null) LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (f != null) "받는 중 ${(f * 100).toInt()}%" else "받는 중",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { ApkInstaller.cancel() }) { Text("취소") }
                        }
                    }
                    is ApkInstaller.Progress.Ready -> {
                        Text(
                            if (p.installOpened) "설치 화면을 열었습니다." else "이 앱의 설치 허용을 켠 뒤 설치를 눌러 주세요.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(onClick = { ApkInstaller.install(ctx) }) { Text("설치") }
                    }
                    is ApkInstaller.Progress.Failed -> {
                        Text(p.reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        Button(onClick = { ApkInstaller.start(ctx, available.remote.versionName, available.remote.sha256) }) {
                            Text("다시 받기")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeSection(current: String, onPick: (String) -> Unit) {
    val options = listOf("system" to "시스템", "light" to "밝게", "dark" to "어둡게")
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("테마", style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (mode, label) ->
                SegmentedButton(
                    selected = current == mode,
                    onClick = { onPick(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                ) { Text(label) }
            }
        }
    }
}
