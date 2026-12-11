package io.github.leepy0.notirelay.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.data.Db
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 선 아이콘 (res/drawable/ic_*.xml) */
@Composable
fun AppIcon(
    @DrawableRes id: Int,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 24.dp,
    contentDescription: String? = null,
) {
    Icon(painterResource(id), contentDescription = contentDescription, tint = tint, modifier = modifier.size(size))
}

/** 흰 카드: 테두리 대신 배경 차이로 묶는다 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = color) {
        Column(content = content)
    }
}

@Composable
fun SectionHeader(title: String, sub: String? = null) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (sub != null) {
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 빈 화면: 이유와 다음 행동을 함께 보여 준다 */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 48.dp)
            Spacer(Modifier.height(4.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** 오류 카드: 무엇이, 왜, 어떻게 해결하는지와 버튼 */
@Composable
fun ErrorCard(
    title: String,
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    SectionCard(modifier, color = scheme.errorContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(R.drawable.ic_alert, tint = scheme.error)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = scheme.error)
            }
            Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
                ) { Text(actionLabel) }
                if (secondaryLabel != null && onSecondary != null) {
                    TextButton(onClick = onSecondary, colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)) {
                        Text(secondaryLabel)
                    }
                }
            }
        }
    }
}

/** 설정 줄의 구분선 */
@Composable
fun RowDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.padding(start = 16.dp))
}

/**
 * 상태 한 줄: 아이콘, 이름, 현재 상태. 상태는 색만이 아니라 아이콘과 글자로 함께 알린다.
 * ok가 true면 체크, false면 경고 아이콘, null이면 아이콘 없이 중립
 */
@Composable
fun StatusRow(
    @DrawableRes icon: Int,
    title: String,
    value: String,
    ok: Boolean?,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = if (trailing != null) 4.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(icon, tint = scheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (ok) {
                    true -> AppIcon(R.drawable.ic_check_circle, tint = scheme.onSurfaceVariant, size = 16.dp)
                    false -> AppIcon(R.drawable.ic_alert, tint = scheme.error, size = 16.dp)
                    null -> Unit
                }
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ok == false) scheme.error else scheme.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) trailing()
    }
}

/** 화면 상태 4가지. 모든 목록 화면은 이 네 가지를 모두 그린다 */
sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data object Empty : UiState<Nothing>
    data class Error(val message: String) : UiState<Nothing>
    data class Content<T>(val data: T) : UiState<T>
}

/**
 * DB에서 읽어 화면 상태로 만든다. DB에 쓰기가 일어나거나 keys가 바뀌면 다시 읽는다.
 * 다시 읽는 동안에는 이전 내용을 그대로 보여 준다 (깜빡임 방지)
 */
@Composable
fun <T> dbState(vararg keys: Any?, isEmpty: (T) -> Boolean = { false }, load: (Db) -> T): UiState<T> {
    val ctx = LocalContext.current.applicationContext
    val change by Db.changes.collectAsStateWithLifecycle()
    val state = produceState<UiState<T>>(UiState.Loading, change, *keys) {
        value = withContext(Dispatchers.IO) {
            val result: UiState<T> = try {
                val data = load(Db.get(ctx))
                if (isEmpty(data)) UiState.Empty else UiState.Content(data)
            } catch (e: Exception) {
                UiState.Error(e.message ?: e.javaClass.simpleName)
            }
            result
        }
    }
    return state.value
}

/** 화면으로 돌아올 때와 일정 시간마다 올라가는 값. 권한 상태와 "n분 전" 표시를 새로 고치는 데 쓴다 */
@Composable
fun rememberRefreshTick(periodMs: Long = 30_000): Int {
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    LaunchedEffect(periodMs) {
        while (true) {
            delay(periodMs)
            tick++
        }
    }
    return tick
}
