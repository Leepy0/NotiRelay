package io.github.leepy0.notirelay.notif

import android.content.Context
import io.github.leepy0.notirelay.core.CollectRules
import io.github.leepy0.notirelay.core.Incoming
import io.github.leepy0.notirelay.core.Jsonl
import io.github.leepy0.notirelay.core.Parsers
import io.github.leepy0.notirelay.core.Times
import io.github.leepy0.notirelay.core.Verdict
import io.github.leepy0.notirelay.data.Db
import io.github.leepy0.notirelay.data.Prefs
import io.github.leepy0.notirelay.drive.Uploader
import java.security.MessageDigest

/** 알림 한 건을 판정하고, 원본 로그와 결제 기록으로 저장한다 */
object Collector {
    /** 같은 내용의 알림이 이 시간 안에 다시 오면 중복으로 본다 (알림이 갱신되며 다시 올라오는 경우) */
    private const val DEDUPE_WINDOW_MS = 10 * 60_000L

    /** 원본 로그 보관 기간 */
    private const val LOG_KEEP_MS = 90L * 24 * 60 * 60_000

    @Synchronized
    fun handle(ctx: Context, n: Incoming, extras: String) {
        val db = Db.get(ctx)
        // 금액이 없거나 개인 대화면 null: 아무것도 남기지 않는다
        val decision = CollectRules.decide(n, db.targets()) ?: return

        // 파일 날짜는 알림을 받은 날 (한국 시간)
        val day = Times.atSeoul(n.postTime).toLocalDate().toString()

        // 같은 내용이 방금 들어왔으면 기록하지 않는다. 진짜 두 번 결제한 경우를 놓치지 않도록 로그에는 한 번 남긴다
        val hash = sha1("${n.pkg}\n${n.title}\n${n.text}")
        val recent = db.recentLogCount(hash, n.postTime - DEDUPE_WINDOW_MS)
        if (recent > 0) {
            if (recent == 1) {
                db.insertLog(
                    receivedAt = n.postTime, day = day, pkg = n.pkg, title = n.title,
                    body = if (decision.keepBody) n.text else "",
                    verdict = Verdict.DROP, reason = "10분 안에 같은 내용 반복", src = decision.src,
                    hash = hash, extras = "", recordJson = null, keepBody = decision.keepBody,
                )
                if (decision.keepBody) {
                    db.markDirty(Db.KIND_LOG, day)
                    upload(ctx)
                }
            }
            return
        }
        val record = if (decision.verdict == Verdict.SAVE) Parsers.toRecord(n, decision.src ?: n.pkg) else null
        // 다른 앱이 이미 알린 같은 결제면 그 줄에 합친다 (새 줄을 만들지 않는다)
        val merged = record != null && db.mergeIntoDuplicate(n.postTime, record)

        db.insertLog(
            receivedAt = n.postTime,
            day = day,
            pkg = n.pkg,
            title = n.title,
            body = if (decision.keepBody) n.text else "",
            verdict = decision.verdict,
            reason = if (merged) "다른 앱이 알린 같은 결제에 합침" else decision.reason,
            src = decision.src,
            hash = hash,
            extras = if (decision.keepBody) extras else "",
            recordJson = record?.let(Jsonl::encode),
            keepBody = decision.keepBody,
        )
        if (merged) {
            upload(ctx)
        } else if (record != null) {
            db.insertRecord(n.postTime, day, record)
            upload(ctx)
        } else if (decision.keepBody) {
            // 기록되지 않은 금액 알림은 Drive의 후보 로그로 올린다
            db.markDirty(Db.KIND_LOG, day)
            upload(ctx)
        }
        db.pruneLogs(System.currentTimeMillis() - LOG_KEEP_MS)
        Prefs.update(ctx) { it.copy(lastReceivedAt = n.postTime) }
    }

    /** Drive가 연결되어 있으면 바로 올리기를 예약한다 */
    private fun upload(ctx: Context) {
        if (Prefs.get(ctx).driveLinked) runCatching { Uploader.now(ctx) }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
