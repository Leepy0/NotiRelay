package io.github.leepy0.notirelay.drive

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.common.api.ApiException
import io.github.leepy0.notirelay.BuildConfig
import io.github.leepy0.notirelay.core.Times
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 예약된 업로드 한 번 (주기 실행, 새 기록, "지금 올리기" 버튼이 모두 이 작업을 쓴다) */
class UploadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Uploader.run(applicationContext)
        return Result.success()
    }
}

/**
 * Drive 업로드. 폰의 DB가 기준이고, 바뀐 날짜의 파일을 통째로 다시 만들어 덮어쓴다.
 *   NotiRelay/raw/payment/YYYY-MM/YYYY-MM-DD.jsonl  결제 기록
 *   NotiRelay/raw/order/YYYY-MM/YYYY-MM-DD.jsonl    주문 메일에서 읽은 품목
 *   NotiRelay/log/YYYY-MM/YYYY-MM-DD.jsonl          기록되지 않은 금액 알림 (후보 로그)
 *   NotiRelay/meta/sync_log.jsonl                   업로드 이력
 *   NotiRelay/meta/pay_groups.json                  결제수단 분류 (출금처 → 개인·생활비·특수)
 */
object Uploader {
    const val ROOT = "NotiRelay"
    private val KINDS = listOf(Db.KIND_PAYMENT, Db.KIND_ORDER, Db.KIND_LOG, Db.KIND_META)

    /** 진행 상태. null이면 쉬는 중 */
    data class Progress(val done: Int, val total: Int)

    val progress = MutableStateFlow<Progress?>(null)

    private val lock = Mutex()
    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** 15분마다 밀린 것이 있는지 확인한다 (앱 시작 때 한 번 등록) */
    fun schedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "upload", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UploadWorker>(15, TimeUnit.MINUTES).setConstraints(net).build(),
        )
    }

    /** 바로 올리기: 새 기록이 들어왔을 때와 "지금 올리기" 버튼. 이미 예약되어 있으면 그대로 둔다 */
    fun now(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "upload_now", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<UploadWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).setConstraints(net).build(),
        )
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 화면의 "지금 올리기": 예약하지 않고 바로 돌린다.
     * 네트워크가 없으면 기다리지 않고 곧바로 실패 이유를 보여 주기 위해서다
     */
    fun runInApp(ctx: Context) {
        val app = ctx.applicationContext
        if (progress.value != null) return
        progress.value = Progress(0, 0)
        appScope.launch {
            try {
                run(app)
            } finally {
                progress.value = null
            }
        }
    }

    /** 주기 작업과 버튼 작업이 겹쳐도 같은 파일을 두 번 만들지 않도록 한 번에 하나만 돈다 */
    suspend fun run(ctx: Context) = lock.withLock {
        if (!Prefs.get(ctx).driveLinked) return@withLock
        withContext(Dispatchers.IO) {
            val db = Db.get(ctx)
            // 올릴 것이 없으면 네트워크를 쓰지 않고 끝낸다
            if (db.dirtyCount() == 0) return@withContext

            val errors = mutableListOf<String>()
            val uploaded = linkedMapOf(Db.KIND_PAYMENT to 0, Db.KIND_ORDER to 0, Db.KIND_LOG to 0)
            var files = 0
            try {
                val token = DriveAuth.token(ctx)
                if (token == null) {
                    errors += "Google Drive 로그인이 풀렸습니다. 설정에서 다시 연결해 주세요."
                } else {
                    val drive = Drive(token, db)
                    // 올리는 사이에 들어온 기록까지 올리도록 몇 번 더 돈다
                    var pass = 0
                    while (pass++ < 3 && errors.isEmpty()) {
                        val todo = KINDS.flatMap { kind -> db.dirtyDays(kind).map { kind to it } }
                        if (todo.isEmpty()) break
                        for ((i, item) in todo.withIndex()) {
                            val (kind, day) = item
                            progress.value = Progress(i, todo.size)
                            try {
                                val n = when (kind) {
                                    Db.KIND_PAYMENT -> uploadPayments(drive, db, day)
                                    Db.KIND_ORDER -> uploadOrders(drive, db, day)
                                    Db.KIND_META -> uploadMeta(drive, db, day)
                                    else -> uploadLogs(drive, db, day)
                                }
                                if (kind != Db.KIND_META) uploaded[kind] = (uploaded[kind] ?: 0) + n
                                files++
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                errors += describe(e)
                                // 네트워크나 인증 문제면 나머지 날짜도 같은 이유로 실패하므로 여기서 멈춘다
                                break
                            }
                        }
                    }
                    if (files > 0) runCatching { appendLog(drive, db, uploaded, errors) }
                }
            } catch (e: CancellationException) {
                progress.value = null
                throw e
            } catch (e: Exception) {
                errors += describe(e)
            }
            progress.value = null
            val now = System.currentTimeMillis()
            Prefs.update(ctx) {
                it.copy(
                    lastUploadAt = if (files > 0 && errors.isEmpty()) now else it.lastUploadAt,
                    lastUploadTriedAt = now,
                    lastUploadError = errors.take(3).joinToString("\n") + if (errors.size > 3) "\n외 ${errors.size - 3}건" else "",
                )
            }
        }
    }

    /** 오류를 무엇이 문제이고 어떻게 되는지로 풀어 쓴다 (예외 원문을 그대로 보여 주지 않는다) */
    private fun describe(e: Exception): String = when {
        e is ApiException -> DriveAuth.explain(e)
        e is HttpException && e.code == 401 -> "Google 인증이 만료되었습니다. 다음 시도에서 다시 받습니다."
        e is HttpException && e.code == 403 ->
            "Drive가 요청을 거부했습니다 (403). Google Cloud 프로젝트에서 Google Drive API가 켜져 있는지 확인해 주세요."
        e is HttpException -> "Drive 오류 ${e.code}. 잠시 뒤 다시 시도합니다."
        e is IOException -> "네트워크에 연결하지 못했습니다. 연결되면 다시 시도합니다."
        else -> "알 수 없는 오류 (${e.javaClass.simpleName}). 잠시 뒤 다시 시도합니다."
    }

    /** meta 폴더 파일. 지금은 결제수단 분류 하나 */
    private suspend fun uploadMeta(drive: Drive, db: Db, name: String): Int {
        if (name == Db.META_PAY_GROUPS) {
            val body = db.payGroupsJson().toByteArray()
            val id = retryFolders(drive) { drive.put(drive.folder(listOf(ROOT, "meta")), "pay_groups.json", db.kv("file:pay_groups"), body) }
            db.setKv("file:pay_groups", id)
        }
        db.clearDirty(Db.KIND_META, name)
        return 0
    }

    /** 그날 결제 기록 파일을 통째로 덮어쓴다. 돌려주는 값은 줄 수 */
    private suspend fun uploadPayments(drive: Drive, db: Db, day: String): Int {
        val lines = db.recordLines(day)
        if (lines.isEmpty()) {
            // 기록을 지워 그날이 비었으면, 이미 올린 파일도 빈 파일로 덮어쓴다
            if (db.kv("file:payment:$day") != null) {
                putDayFile(drive, db, listOf(ROOT, "raw", "payment", day.substring(0, 7)), "file:payment:$day", day, ByteArray(0))
            }
            db.clearDirty(Db.KIND_PAYMENT, day)
            return 0
        }
        val body = lines.joinToString("") { it.second + "\n" }.toByteArray()
        putDayFile(drive, db, listOf(ROOT, "raw", "payment", day.substring(0, 7)), "file:payment:$day", day, body)
        db.finishRecordUpload(day, lines.maxOf { it.first })
        return lines.size
    }

    /** 그날 주문 품목 파일 (주문 메일에서 읽은 것) */
    private suspend fun uploadOrders(drive: Drive, db: Db, day: String): Int {
        val lines = db.orderLines(day)
        if (lines.isEmpty()) {
            db.clearDirty(Db.KIND_ORDER, day)
            return 0
        }
        val body = lines.joinToString("") { it.second + "\n" }.toByteArray()
        putDayFile(drive, db, listOf(ROOT, "raw", "order", day.substring(0, 7)), "file:order:$day", day, body)
        db.finishOrderUpload(day, lines.maxOf { it.first })
        return lines.size
    }

    /** 그날 후보 로그 파일: 금액은 있었지만 기록하지 않은 알림. 본문을 남기지 않은 알림(메신저 개인 대화)은 올리지 않는다 */
    private suspend fun uploadLogs(drive: Drive, db: Db, day: String): Int {
        val rows = db.logsForUpload(day)
        if (rows.isEmpty()) {
            db.clearDirty(Db.KIND_LOG, day)
            return 0
        }
        val body = rows.joinToString("") { r ->
            JSONObject()
                .put("at", Times.iso(r.receivedAt))
                .put("pkg", r.pkg)
                .put("title", r.title)
                .put("text", r.body)
                .put("verdict", r.verdict.label)
                .put("reason", r.reason)
                .toString().replace("\\/", "/") + "\n"
        }.toByteArray()
        putDayFile(drive, db, listOf(ROOT, "log", day.substring(0, 7)), "file:log:$day", day, body)
        db.finishLogUpload(day, rows.maxOf { it.id })
        return rows.size
    }

    private suspend fun putDayFile(drive: Drive, db: Db, path: List<String>, idKey: String, day: String, body: ByteArray) {
        val id = retryFolders(drive) { drive.put(drive.folder(path), "$day.jsonl", db.kv(idKey), body) }
        db.setKv(idKey, id)
    }

    /** meta/sync_log.jsonl에 한 줄 추가 (받아서 붙인 뒤 다시 올린다) */
    private suspend fun appendLog(drive: Drive, db: Db, uploaded: Map<String, Int>, errors: List<String>) {
        val line = JSONObject()
            .put("time", Times.iso(System.currentTimeMillis()))
            .put("version", BuildConfig.VERSION_NAME)
            .put("uploaded", JSONObject(uploaded as Map<*, *>))
            .put("pending", db.pendingCount())
            .put("errors", JSONArray(errors))
            .toString() + "\n"
        retryFolders(drive) {
            val meta = drive.folder(listOf(ROOT, "meta"))
            val id = db.kv("file:sync_log") ?: drive.find("sync_log.jsonl", meta)
            val old = id?.let { runCatching { drive.download(it) }.getOrNull() } ?: ByteArray(0)
            db.setKv("file:sync_log", drive.put(meta, "sync_log.jsonl", id, old + line.toByteArray()))
        }
    }

    /** 기억한 폴더가 지워졌으면(404) 폴더 id를 잊고 한 번 더 한다 */
    private suspend fun <T> retryFolders(drive: Drive, block: suspend () -> T): T = try {
        block()
    } catch (e: HttpException) {
        if (e.code != 404) throw e
        drive.forgetFolders()
        block()
    }
}
