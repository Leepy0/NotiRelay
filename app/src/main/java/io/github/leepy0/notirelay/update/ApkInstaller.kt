package io.github.leepy0.notirelay.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 새 버전 APK를 앱이 직접 받아 SHA-256을 확인한 뒤 시스템 설치 화면을 연다 */
object ApkInstaller {
    sealed interface Progress {
        /** 받는 중. fraction은 0~1, 크기를 모르면 null */
        data class Downloading(val versionName: String, val fraction: Float?) : Progress

        /** 다 받음. installOpened가 false면 설치 허용 설정이 필요하다 */
        data class Ready(val versionName: String, val installOpened: Boolean) : Progress
        data class Failed(val versionName: String, val reason: String) : Progress
    }

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress

    private const val DIR = "update"
    private const val APK_MIME = "application/vnd.android.package-archive"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private class ChecksumException : Exception()

    private fun apkFile(app: Context) = File(File(app.cacheDir, DIR), "NotiRelay.apk")

    /** 받기 시작. 이미 받는 중이면 그대로 둔다 */
    fun start(ctx: Context, versionName: String, sha256: String) {
        if (_progress.value is Progress.Downloading) return
        val app = ctx.applicationContext
        job?.cancel()
        _progress.value = Progress.Downloading(versionName, 0f)
        job = scope.launch {
            try {
                download(app, sha256) { f -> _progress.value = Progress.Downloading(versionName, f) }
                _progress.value = Progress.Ready(versionName, install(app))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ChecksumException) {
                _progress.value = Progress.Failed(versionName, "받은 파일이 손상되어 지웠습니다. 다시 받아 주세요.")
            } catch (e: Exception) {
                _progress.value = Progress.Failed(versionName, "받지 못했습니다. 연결을 확인하고 다시 받아 주세요.")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _progress.value = null
    }

    /** 업데이트가 끝난 뒤 지난 APK 정리 */
    fun cleanup(ctx: Context) {
        job?.cancel()
        File(ctx.cacheDir, DIR).deleteRecursively()
        _progress.value = null
    }

    private suspend fun download(app: Context, expected: String, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        // 기대값이 없으면 확인할 수 없으므로 받지 않는다 (빈 값을 통과시키면 무결성 검사가 꺼진다)
        if (expected.isEmpty()) throw IOException("no sha256")
        val out = apkFile(app).apply {
            parentFile?.mkdirs()
            delete()
        }
        val md = MessageDigest.getInstance("SHA-256")
        val conn = (URL(Updater.APK_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    var last = -1
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        md.update(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = (read * 100 / total).toInt()
                            if (pct != last) {
                                last = pct
                                onProgress(pct / 100f)
                            }
                        }
                    }
                }
            }
            if (total > 0 && out.length() != total) throw IOException("incomplete")
        } catch (e: Exception) {
            out.delete()
            throw e
        } finally {
            conn.disconnect()
        }
        if (md.digest().joinToString("") { "%02x".format(it) } != expected) {
            out.delete()
            throw ChecksumException()
        }
        out
    }

    /** 받아 둔 APK의 설치 화면을 연다. 설치 허용이 꺼져 있으면 그 설정 화면을 열고 false */
    fun install(app: Context): Boolean {
        val file = apkFile(app)
        if (!file.isFile) return false
        if (!app.packageManager.canRequestPackageInstalls()) {
            runCatching {
                app.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return false
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            app.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    }
}
