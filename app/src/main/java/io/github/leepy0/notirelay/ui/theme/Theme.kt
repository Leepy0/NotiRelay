package io.github.leepy0.notirelay.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 테마 토큰은 이 파일 한 곳에만 둔다. 화면 코드에서는 MaterialTheme와 LocalExtraColors만 쓴다.
 * 평소 화면은 중립 회색과 강조색(파랑) 하나, 상태색은 경고(노랑)와 오류(빨강)에만 쓴다.
 * 업무용 앱이라 dynamic color는 쓰지 않고 색상표를 고정한다
 */
@Immutable
data class ExtraColors(
    /** 경고 배경 (unknown 기록, 오래된 데이터) */
    val warnContainer: Color,
    val onWarnContainer: Color,
)

private val LightExtra = ExtraColors(warnContainer = Color(0xFFFFF1D6), onWarnContainer = Color(0xFF7A4A00))
private val DarkExtra = ExtraColors(warnContainer = Color(0xFF4D3600), onWarnContainer = Color(0xFFFFD68A))

val LocalExtraColors = staticCompositionLocalOf { LightExtra }

private val LightScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE6FB),
    onPrimaryContainer = Color(0xFF153A9E),
    secondary = Color(0xFF565C66),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE6FB),
    onSecondaryContainer = Color(0xFF153A9E),
    tertiary = Color(0xFF565C66),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF3F4F6),
    onBackground = Color(0xFF1B1D21),
    surface = Color(0xFFF3F4F6),
    onSurface = Color(0xFF1B1D21),
    surfaceVariant = Color(0xFFE9EBEF),
    onSurfaceVariant = Color(0xFF565C66),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFE9EBEF),
    surfaceContainerHighest = Color(0xFFE9EBEF),
    // 입력칸 테두리 등은 배경 대비 3:1 이상 (바이블 기준)
    outline = Color(0xFF7D838C),
    outlineVariant = Color(0xFFD3D7DE),
    error = Color(0xFFA8201A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFCE9E7),
    onErrorContainer = Color(0xFFA8201A),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF9DB7FF),
    onPrimary = Color(0xFF0B2A78),
    primaryContainer = Color(0xFF1F3A8A),
    onPrimaryContainer = Color(0xFFDCE6FB),
    secondary = Color(0xFFB4BAC4),
    onSecondary = Color(0xFF1B1D21),
    secondaryContainer = Color(0xFF1F3A8A),
    onSecondaryContainer = Color(0xFFDCE6FB),
    tertiary = Color(0xFFB4BAC4),
    onTertiary = Color(0xFF1B1D21),
    background = Color(0xFF111317),
    onBackground = Color(0xFFE6E8EC),
    surface = Color(0xFF111317),
    onSurface = Color(0xFFE6E8EC),
    surfaceVariant = Color(0xFF2A2D34),
    onSurfaceVariant = Color(0xFFB4BAC4),
    surfaceContainerLowest = Color(0xFF1B1D22),
    surfaceContainerLow = Color(0xFF1B1D22),
    surfaceContainer = Color(0xFF1B1D22),
    surfaceContainerHigh = Color(0xFF2A2D34),
    surfaceContainerHighest = Color(0xFF2A2D34),
    outline = Color(0xFF8D939C),
    outlineVariant = Color(0xFF3A3E47),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF5F0F0A),
    errorContainer = Color(0xFF7A1712),
    onErrorContainer = Color(0xFFFFDAD6),
)

/** 모서리 둥글기는 8과 16 두 가지만 쓴다 (버튼은 기본 알약 모양) */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

@Composable
fun NotiRelayTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExtraColors provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            shapes = AppShapes,
            content = content,
        )
    }
}
