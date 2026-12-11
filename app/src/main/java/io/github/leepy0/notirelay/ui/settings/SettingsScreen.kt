@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.leepy0.notirelay.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.ui.SubScaffold
import io.github.leepy0.notirelay.ui.ago
import io.github.leepy0.notirelay.ui.components.SectionCard
import io.github.leepy0.notirelay.ui.components.SectionHeader
import io.github.leepy0.notirelay.update.ApkInstaller
import io.github.leepy0.notirelay.update.Updater
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val prefs by Prefs.flow(ctx).collectAsStateWithLifecycle()

    SubScaffold("설정", onBack) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            SectionHeader("앱")
            SectionCard {
                UpdateSection(checkedAt = prefs.updateCheckedAt)
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                ThemeSection(current = prefs.theme, onPick = { mode -> Prefs.update(ctx) { it.copy(theme = mode) } })
            }
        }
    }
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
