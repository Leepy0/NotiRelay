package io.github.leepy0.notirelay.ui.rawlog

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.ui.TabScaffold
import io.github.leepy0.notirelay.ui.components.EmptyState

@Composable
fun RawLogScreen(onOpenSettings: () -> Unit) {
    TabScaffold("원본 로그", onOpenSettings) { inner ->
        EmptyState(
            icon = R.drawable.ic_log,
            title = "아직 로그가 없습니다",
            body = "금액이 들어 있는 알림이 오면 원문과 판정 결과가 여기에 쌓입니다.",
            modifier = Modifier.padding(inner),
        )
    }
}
