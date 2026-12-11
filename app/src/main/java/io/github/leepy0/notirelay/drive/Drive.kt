package io.github.leepy0.notirelay.drive

import android.content.Context
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, msg: String) : IOException("HTTP $code $msg")

/**
 * Google Drive 로그인 (drive.file 범위: 이 앱이 만든 파일만 읽고 쓴다).
 * 앱 코드에 클라이언트 ID는 없다. Google이 패키지 이름과 서명 지문으로 앱을 알아본다
 */
object DriveAuth {
    private val request = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file")))
        .build()

    /** 연결 시도 결과 */
    sealed interface Step {
        /** 연결됨 */
        data object Linked : Step

        /** 사용자가 계정을 고르고 허용해야 한다: 이 화면을 띄운 뒤 다시 connect를 부른다 */
        data class NeedsConsent(val sender: IntentSender) : Step

        data class Failed(val message: String) : Step
    }

    /** Drive 연결. 이미 허용했으면 바로 Linked, 아니면 허용 화면을 돌려준다 */
    suspend fun connect(ctx: Context): Step = try {
        val result = Identity.getAuthorizationClient(ctx).authorize(request).await()
        val pending = result.pendingIntent
        when {
            result.hasResolution() && pending != null -> Step.NeedsConsent(pending.intentSender)
            result.accessToken != null -> {
                Prefs.update(ctx) { it.copy(driveLinked = true) }
                Step.Linked
            }
            else -> Step.Failed("Google이 접근 허용을 돌려주지 않았습니다. 다시 시도해 주세요.")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Step.Failed(explain(e))
    }

    /** 조용히 토큰을 받는다. 사용자 확인이 필요하면 null */
    suspend fun token(ctx: Context): String? {
        val result = Identity.getAuthorizationClient(ctx).authorize(request).await()
        return if (result.hasResolution()) null else result.accessToken
    }

    /** 로그인 오류를 무엇이 문제이고 어떻게 고치는지로 풀어 쓴다 */
    fun explain(e: Exception): String {
        val code = (e as? ApiException)?.statusCode
        return when (code) {
            // DEVELOPER_ERROR: 패키지 이름과 서명 지문으로 등록된 Android 클라이언트가 없다
            10 -> "Google Cloud 프로젝트에 이 앱이 등록되어 있지 않습니다 (오류 10). Android 클라이언트를 추가한 뒤 다시 시도해 주세요."
            7 -> "네트워크에 연결할 수 없습니다. 연결을 확인한 뒤 다시 시도해 주세요."
            null -> e.message ?: e.javaClass.simpleName
            else -> "Google 로그인 오류 $code: ${e.message.orEmpty()}"
        }
    }
}

/** Drive REST v3. 폴더 id는 DB의 kv "dir:<경로>"에 기억해 두고 다시 찾지 않는다 */
class Drive(private val token: String, private val db: Db) {
    private val api = "https://www.googleapis.com/drive/v3/files"
    private val upload = "https://www.googleapis.com/upload/drive/v3/files"
    private val jsonl = "application/x-ndjson".toMediaType()

    /** 경로의 폴더 id. 기억한 값이 없으면 찾고, 없으면 만든다 */
    suspend fun folder(path: List<String>): String {
        var parent: String? = null
        for (i in path.indices) {
            val key = "dir:" + path.subList(0, i + 1).joinToString("/")
            parent = db.kv(key) ?: (find(path[i], parent, FOLDER) ?: createFolder(path[i], parent)).also { db.setKv(key, it) }
        }
        return parent!!
    }

    /** 기억한 폴더가 Drive에서 지워졌을 때 */
    fun forgetFolders() = db.deleteKvPrefix("dir:")

    /** 파일 통째 덮어쓰기. id를 모르거나 지워졌으면 이름으로 찾고, 없으면 만든다. 돌려주는 값은 파일 id */
    suspend fun put(parent: String, name: String, knownId: String?, body: ByteArray): String {
        if (knownId != null) {
            try {
                return update(knownId, body)
            } catch (e: HttpException) {
                if (e.code != 404) throw e
            }
        }
        return find(name, parent, null)?.let { update(it, body) } ?: create(parent, name, body)
    }

    suspend fun download(id: String): ByteArray =
        call(Request.Builder().url("$api/$id?alt=media").get()).use { it.body!!.bytes() }

    suspend fun find(name: String, parent: String?, mime: String? = null): String? {
        val q = buildString {
            append("name = '${name.replace("'", "\\'")}' and trashed = false")
            append(" and '${parent ?: "root"}' in parents")
            if (mime != null) append(" and mimeType = '$mime'")
        }
        val url = HttpUrl.Builder().scheme("https").host("www.googleapis.com").addPathSegments("drive/v3/files")
            .addQueryParameter("q", q).addQueryParameter("fields", "files(id)").addQueryParameter("spaces", "drive").build()
        val files = json(call(Request.Builder().url(url).get())).getJSONArray("files")
        return if (files.length() > 0) files.getJSONObject(0).getString("id") else null
    }

    private suspend fun createFolder(name: String, parent: String?): String {
        val meta = JSONObject().put("name", name).put("mimeType", FOLDER)
        if (parent != null) meta.put("parents", JSONArray().put(parent))
        return json(call(Request.Builder().url("$api?fields=id").post(meta.toString().toRequestBody(JSON)))).getString("id")
    }

    private suspend fun create(parent: String, name: String, body: ByteArray): String {
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put(parent))
        val multipart = MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(meta.toString().toRequestBody(JSON))
            .addPart(body.toRequestBody(jsonl))
            .build()
        return json(call(Request.Builder().url("$upload?uploadType=multipart&fields=id").post(multipart))).getString("id")
    }

    private suspend fun update(id: String, body: ByteArray): String =
        json(call(Request.Builder().url("$upload/$id?uploadType=media&fields=id").patch(body.toRequestBody(jsonl)))).getString("id")

    private suspend fun call(b: Request.Builder): Response = withContext(Dispatchers.IO) {
        val r = http.newCall(b.header("Authorization", "Bearer $token").build()).execute()
        if (!r.isSuccessful) {
            val msg = r.body?.string()?.take(200).orEmpty()
            r.close()
            throw HttpException(r.code, msg)
        }
        r
    }

    private fun json(r: Response): JSONObject = r.use { JSONObject(it.body!!.string()) }

    companion object {
        const val FOLDER = "application/vnd.google-apps.folder"
        private val JSON = "application/json; charset=utf-8".toMediaType()
        val http: OkHttpClient = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
    }
}
