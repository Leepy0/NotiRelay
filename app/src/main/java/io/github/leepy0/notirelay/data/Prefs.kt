package io.github.leepy0.notirelay.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 앱 상태와 설정 (작은 값만. 기록과 로그는 DB에 둔다) */
@Serializable
data class AppState(
    /** 테마: system, light, dark */
    val theme: String = "system",
    /** 새 버전을 마지막으로 확인한 시각 (epoch 밀리초, 0이면 확인한 적 없음) */
    val updateCheckedAt: Long = 0,
    /** 알림으로 이미 안내한 새 버전 번호 */
    val updateNotifiedVersion: Int = 0,
    /** 마지막으로 실행한 앱 버전 (업데이트 뒤 받은 APK 정리에 쓴다) */
    val lastRunVersion: Long = 0,
    /** 결제 알림(금액이 든 알림)을 마지막으로 받은 시각 */
    val lastReceivedAt: Long = 0,
    /** Google Drive 연결을 마쳤는지 */
    val driveLinked: Boolean = false,
    /** 마지막으로 업로드에 성공한 시각 */
    val lastUploadAt: Long = 0,
    /** 마지막으로 업로드를 시도한 시각 */
    val lastUploadTriedAt: Long = 0,
    /** 마지막 업로드의 오류 (없으면 빈 값) */
    val lastUploadError: String = "",
    /** 주문 메일을 마지막으로 확인한 시각 */
    val mailCheckedAt: Long = 0,
    /** 마지막 메일 확인의 오류 (없으면 빈 값) */
    val mailError: String = "",
    /** 첫 실행 안내를 끝냈는지 */
    val onboarded: Boolean = false,
)

/** SharedPreferences에 JSON 한 덩어리로 저장하고, 화면은 flow로 구독한다 */
object Prefs {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private const val FILE = "app"
    private const val KEY = "state"
    private var holder: MutableStateFlow<AppState>? = null

    @Synchronized
    private fun holder(ctx: Context): MutableStateFlow<AppState> =
        holder ?: MutableStateFlow(load(ctx)).also { holder = it }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun load(ctx: Context): AppState {
        val saved = prefs(ctx).getString(KEY, null) ?: return AppState()
        return runCatching { json.decodeFromString(AppState.serializer(), saved) }.getOrDefault(AppState())
    }

    fun flow(ctx: Context): StateFlow<AppState> = holder(ctx)

    fun get(ctx: Context): AppState = holder(ctx).value

    @Synchronized
    fun update(ctx: Context, change: (AppState) -> AppState) {
        val h = holder(ctx)
        val next = change(h.value)
        h.value = next
        prefs(ctx).edit().putString(KEY, json.encodeToString(AppState.serializer(), next)).apply()
    }
}
