package io.github.leepy0.notirelay.ui.home

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.ui.TabScaffold
import io.github.leepy0.notirelay.ui.components.EmptyState

@Composable
fun HomeScreen(onOpenSettings: () -> Unit) {
    TabScaffold("NotiRelay", onOpenSettings) { inner ->
        EmptyState(
            icon = R.drawable.ic_bell,
            title = "알림 수집을 준비하고 있습니다",
            body = "이 버전은 설치와 업데이트 확인용입니다. 다음 버전부터 결제 알림을 수집합니다.",
            modifier = Modifier.padding(inner),
        )
    }
}
