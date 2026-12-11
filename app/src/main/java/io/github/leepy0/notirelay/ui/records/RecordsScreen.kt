package io.github.leepy0.notirelay.ui.records

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.ui.TabScaffold
import io.github.leepy0.notirelay.ui.components.EmptyState

@Composable
fun RecordsScreen(onOpenSettings: () -> Unit) {
    TabScaffold("기록", onOpenSettings) { inner ->
        EmptyState(
            icon = R.drawable.ic_receipt,
            title = "아직 기록이 없습니다",
            body = "결제 알림이 수집되면 날짜별로 여기에 보입니다.",
            modifier = Modifier.padding(inner),
        )
    }
}
