@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.leepy0.notirelay.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.leepy0.notirelay.R
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.ui.components.AppIcon
import io.github.leepy0.notirelay.ui.home.HomeScreen
import io.github.leepy0.notirelay.ui.onboarding.OnboardingScreen
import io.github.leepy0.notirelay.ui.rawlog.RawLogScreen
import io.github.leepy0.notirelay.ui.records.RecordsScreen
import io.github.leepy0.notirelay.ui.settings.SettingsScreen

/** 하단 탭 3개. 설정은 상단 앱 바의 톱니바퀴로 들어간다 */
enum class Tab(val label: String, @DrawableRes val icon: Int) {
    HOME("홈", R.drawable.ic_home),
    RECORDS("기록", R.drawable.ic_receipt),
    RAWLOG("원본 로그", R.drawable.ic_log),
}

@Composable
fun AppRoot(openSettings: Boolean, onOpenSettingsHandled: () -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val prefs by Prefs.flow(ctx).collectAsStateWithLifecycle()
    // 첫 실행이면 안내부터 보여 준다
    if (!prefs.onboarded) {
        OnboardingScreen(onDone = { Prefs.update(ctx) { it.copy(onboarded = true) } })
        return
    }

    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var settings by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(openSettings) {
        if (openSettings) {
            settings = true
            onOpenSettingsHandled()
        }
    }
    BackHandler(enabled = settings) { settings = false }
    BackHandler(enabled = !settings && tab != Tab.HOME) { tab = Tab.HOME }

    // 폭 600dp 이상(폴드 펼침, 태블릿)이면 레일, 설정 화면에서는 숨긴다
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val layoutType = when {
        settings -> NavigationSuiteType.None
        wide -> NavigationSuiteType.NavigationRail
        else -> NavigationSuiteType.NavigationBar
    }

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            Tab.entries.forEach { t ->
                item(
                    selected = t == tab,
                    onClick = { tab = t },
                    icon = { AppIcon(t.icon) },
                    label = { Text(t.label) },
                )
            }
        },
        layoutType = layoutType,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            // 펼친 화면에서 줄이 너무 길어지지 않게 폭을 제한한다
            Box(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                val toSettings = { settings = true }
                when {
                    settings -> SettingsScreen(onBack = { settings = false })
                    tab == Tab.HOME -> HomeScreen(onOpenSettings = toSettings, onOpenRecords = { tab = Tab.RECORDS })
                    tab == Tab.RECORDS -> RecordsScreen(onOpenSettings = toSettings)
                    else -> RawLogScreen(onOpenSettings = toSettings)
                }
            }
        }
    }
}

/** 탭 화면 공통 틀: 제목과 설정 버튼이 있는 상단 앱 바 */
@Composable
fun TabScaffold(title: String, onOpenSettings: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onOpenSettings) { AppIcon(R.drawable.ic_settings, contentDescription = "설정") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        content = content,
    )
}

/** 하위 화면 공통 틀: 뒤로 가기가 있는 상단 앱 바 */
@Composable
fun SubScaffold(title: String, onBack: () -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { AppIcon(R.drawable.ic_back, contentDescription = "뒤로") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        content = content,
    )
}
