@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.leepy0.notirelay.ui.onboarding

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.system.Access
import io.github.leepy0.notirelay.ui.components.AppIcon
import io.github.leepy0.notirelay.ui.components.SectionCard
import io.github.leepy0.notirelay.ui.components.rememberDriveConnect
import io.github.leepy0.notirelay.ui.components.rememberRefreshTick

/** 안내의 한 단계 */
private class Step(
    val title: String,
    val body: String,
    val done: Boolean,
    /** 아직 안 했을 때 화면 아래 버튼의 글자와 동작 */
    val actionLabel: String,
    val action: () -> Unit,
)

/**
 * 첫 실행 안내: 수집에 필요한 세 가지를 순서대로 끝내게 돕는다.
 * 화면 아래 버튼 하나가 "다음에 할 일"을 가리키고, 끝난 단계는 체크로 바뀐다
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val prefs by Prefs.flow(ctx).collectAsStateWithLifecycle()
    val drive = rememberDriveConnect()
    // 설정 화면에서 돌아오면 권한 상태를 다시 읽는다
    val tick = rememberRefreshTick(periodMs = 5_000)
    val access = remember(tick) { Access.notificationAccess(ctx) }
    val battery = remember(tick) { Access.batteryExempt(ctx) }

    val steps = listOf(
        Step(
            title = "알림 접근 허용",
            body = "결제 알림을 읽는 데 필요합니다. 스위치가 잠겨 있으면 앱 정보 화면 오른쪽 위 메뉴에서 \"제한된 설정 허용\"을 먼저 누릅니다.",
            done = access,
            actionLabel = "알림 접근 설정 열기",
            action = { Access.openNotificationAccess(ctx) },
        ),
        Step(
            title = "Google Drive 연결",
            body = "기록을 내 드라이브의 NotiRelay 폴더에 날짜별 파일로 올립니다. 이 앱이 만든 파일만 읽고 쓸 수 있습니다.",
            done = prefs.driveLinked,
            actionLabel = if (drive.busy) "연결하는 중" else "Google Drive 연결",
            action = drive.start,
        ),
        Step(
            title = "배터리 최적화 제외",
            body = "화면이 꺼져 있어도 수집과 업로드가 밀리지 않게 합니다.",
            done = battery,
            actionLabel = "배터리 최적화 제외하기",
            action = { Access.requestBatteryExempt(ctx) },
        ),
    )
    val next = steps.firstOrNull { !it.done }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("시작하기", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "결제 알림을 모아 Google Drive에 저장합니다. 아래 세 가지를 끝내면 바로 수집을 시작합니다.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                )
                steps.forEachIndexed { i, step -> StepCard(number = i + 1, step = step, current = step === next) }
                if (!access) {
                    TextButton(onClick = { Access.openAppInfo(ctx) }) { Text("앱 정보 열기 (제한된 설정 허용)") }
                }
                val driveError = drive.error
                if (driveError != null) {
                    Row(
                        Modifier.padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppIcon(R.drawable.ic_alert, tint = MaterialTheme.colorScheme.error, size = 20.dp)
                        Text(driveError, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = next?.action ?: onDone,
                    enabled = !drive.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text(next?.actionLabel ?: "수집 시작하기") }
                if (next != null) {
                    TextButton(onClick = onDone) { Text("나머지는 나중에 하기") }
                }
            }
        }
    }
}

/** 단계 카드: 끝났는지를 아이콘과 글자로 함께 알린다 */
@Composable
private fun StepCard(number: Int, step: Step, current: Boolean) {
    val scheme = MaterialTheme.colorScheme
    SectionCard {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step.done) AppIcon(R.drawable.ic_check_circle, tint = scheme.primary)
            else Text(
                "$number",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (current) scheme.primary else scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(step.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(step.body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                Text(
                    if (step.done) "완료" else if (current) "지금 할 일" else "아직 안 함",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (step.done || current) scheme.primary else scheme.onSurfaceVariant,
                )
            }
        }
    }
}
