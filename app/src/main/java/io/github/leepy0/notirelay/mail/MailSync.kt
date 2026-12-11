package io.github.leepy0.notirelay.mail

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.leepy0.notirelay.core.MailParsers
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.drive.Uploader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** 한 시간마다 주문 메일을 확인한다 */
class MailWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        MailSync.run(applicationContext)
        return Result.success()
    }
}

/**
 * 주문 메일 읽기: 연결해 둔 메일함에서 쿠팡·SSG·네이버페이의 주문 메일을 찾아 품목을 뽑는다.
 * 메일 본문은 저장하지 않고 뽑은 품목만 남긴다. 받는 분 이름·연락처·주소는 읽지 않는다
 */
object MailSync {
    /** 처음 연결했을 때 거슬러 올라가 읽는 기간 */
    private const val FIRST_LOOKBACK_MS = 90L * 24 * 60 * 60_000

    /** 다음 확인부터는 마지막 확인 시각에서 이만큼 겹쳐 읽는다 (IMAP 날짜 검색은 하루 단위) */
    private const val OVERLAP_MS = 3L * 24 * 60 * 60_000

    /** 확인하는 중인지 */
    val running = MutableStateFlow(false)

    private val lock = Mutex()
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun schedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "mail", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MailWorker>(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    /** 화면의 "지금 확인" */
    fun runInApp(ctx: Context) {
        val app = ctx.applicationContext
        appScope.launch { run(app) }
    }

    suspend fun run(ctx: Context) = lock.withLock {
        val accounts = MailProvider.entries.mapNotNull { p -> MailAccounts.get(ctx, p)?.let { p to it } }
        if (accounts.isEmpty()) return@withLock
        running.value = true
        try {
            withContext(Dispatchers.IO) {
                val db = Db.get(ctx)
                val errors = ArrayList<String>()
                var added = 0
                for ((provider, login) in accounts) {
                    try {
                        val now = System.currentTimeMillis()
                        val sinceKey = "mail_since:${provider.id}:${login.user}"
                        val since = db.kv(sinceKey)?.toLongOrNull()?.minus(OVERLAP_MS) ?: (now - FIRST_LOOKBACK_MS)
                        val mails = MailClient.fetch(provider, login, since, db::mailSeen)
                        for (mail in mails) {
                            // null이면 주문 메일이 아니다 (계정 안내, 결제 완료 메일 등): 다시 받지 않도록 읽은 것으로만 적어 둔다
                            val items = MailParsers.parse(mail.message)
                            if (items == null) {
                                db.insertMail(mail.messageId, provider.id, mail.message.sentAt, "skip", emptyList())
                                continue
                            }
                            db.insertMail(mail.messageId, provider.id, mail.message.sentAt, sourceOf(mail.message.from), items)
                            added += items.size
                        }
                        db.setKv(sinceKey, now.toString())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: MailException) {
                        errors += e.message.orEmpty()
                    } catch (e: Exception) {
                        errors += "${provider.label}: 메일을 읽지 못했습니다 (${e.javaClass.simpleName})."
                    }
                }
                Prefs.update(ctx) { it.copy(mailCheckedAt = System.currentTimeMillis(), mailError = errors.joinToString("\n")) }
                if (added > 0 && Prefs.get(ctx).driveLinked) runCatching { Uploader.now(ctx) }
            }
        } finally {
            running.value = false
        }
    }

    private fun sourceOf(from: String): String = when {
        from.contains("coupang", ignoreCase = true) -> "coupang"
        from.contains("ssg", ignoreCase = true) -> "ssg"
        from.contains("naver", ignoreCase = true) -> "naverpay"
        else -> "unknown"
    }
}
