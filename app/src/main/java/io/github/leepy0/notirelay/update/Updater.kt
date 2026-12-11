package io.github.leepy0.notirelay.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import io.github.leepy0.notirelay.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.HttpURLConnection
import java.net.URL

/**
 * 새 버전 확인 (GitHub 'latest' 릴리스의 version.json, 공개 레포라 인증 불필요).
 * 받기·설치는 ApkInstaller가 맡는다
 */
object Updater {
    private const val TAG = "Updater"
    private const val BASE = "https://github.com/Leepy0/NotiRelay/releases/download/latest"
    private const val VERSION_URL = "$BASE/version.json"
    const val APK_URL = "$BASE/NotiRelay.apk"

    /** 앱 안에서 받지 못할 때의 대안: 릴리스 페이지 */
    const val RELEASE_PAGE = "https://github.com/Leepy0/NotiRelay/releases/tag/latest"

    @Serializable
    data class Note(val v: Int, val s: String)

    @Serializable
    data class Remote(
        val versionCode: Int,
        val versionName: String,
        val sha: String = "",
        val sha256: String = "",
        val size: Long = 0,
        val notes: List<Note> = emptyList(),
    )

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val remote: Remote) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    fun installedVersionCode(ctx: Context): Long =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode

    fun installedVersionName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /**
     * 새 버전 확인. 새 버전이 있으면 Remote, 없거나 실패하면 null
     * @param silent true면 실패해도 Failed로 표시하지 않는다 (자동 확인)
     */
    suspend fun check(ctx: Context, silent: Boolean = true): Remote? = withContext(Dispatchers.IO) {
        if (_state.value == State.Checking) return@withContext null
        val before = _state.value
        _state.value = State.Checking
        val remote = runCatching {
            Prefs.json.decodeFromString(Remote.serializer(), httpGetText(VERSION_URL))
        }.onFailure { Log.w(TAG, "버전 확인 실패", it) }.getOrNull()

        // 실제로 확인에 성공했을 때만 기록한다 (오프라인 실패를 '방금 확인'으로 보이지 않게)
        if (remote != null) Prefs.update(ctx) { it.copy(updateCheckedAt = System.currentTimeMillis()) }
        when {
            remote == null -> {
                _state.value = if (silent) before else State.Failed("버전 정보를 받지 못했습니다. 인터넷 연결을 확인해 주세요.")
                null
            }
            remote.versionCode > installedVersionCode(ctx) -> {
                _state.value = State.Available(remote)
                remote
            }
            else -> {
                _state.value = State.UpToDate
                null
            }
        }
    }

    /** 설치된 버전 이후의 변경 내역 */
    fun notesSince(ctx: Context, remote: Remote): List<Note> {
        val cur = installedVersionCode(ctx)
        return remote.notes.filter { it.v > cur }
    }

    fun browserIntent(url: String = RELEASE_PAGE): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun httpGetText(url: String): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            val code = c.responseCode
            if (code !in 200..299) error("HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
