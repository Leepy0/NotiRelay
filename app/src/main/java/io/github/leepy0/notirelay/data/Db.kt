package io.github.leepy0.notirelay.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.leepy0.notirelay.core.CollectRules
import io.github.leepy0.notirelay.core.DefaultTargets
import io.github.leepy0.notirelay.core.Dedupe
import io.github.leepy0.notirelay.core.Incoming
import io.github.leepy0.notirelay.core.MailParsers
import io.github.leepy0.notirelay.core.PayGroups
import io.github.leepy0.notirelay.core.Jsonl
import io.github.leepy0.notirelay.core.OrderJsonl
import io.github.leepy0.notirelay.core.OrderRecord
import io.github.leepy0.notirelay.core.PaymentRecord
import io.github.leepy0.notirelay.core.Parsers
import io.github.leepy0.notirelay.core.RecordType
import io.github.leepy0.notirelay.core.Target
import io.github.leepy0.notirelay.core.TargetKind
import io.github.leepy0.notirelay.core.Verdict
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.coroutines.flow.update

/** 원본 로그 한 줄: 금액이 들어 있던 알림과 판정 결과 */
data class LogRow(
    val id: Long,
    val receivedAt: Long,
    val pkg: String,
    val title: String,
    /** 본문. 목록에 없는 메신저 발신자의 알림은 비어 있다 */
    val body: String,
    val verdict: Verdict,
    val reason: String,
    val src: String?,
    val extras: String,
    /** 저장된 경우 기록의 jsonl 한 줄 */
    val recordJson: String?,
)

/** 결제 기록 한 건 */
data class RecordRow(
    val id: Long,
    val receivedAt: Long,
    val day: String,
    val record: PaymentRecord,
    val uploaded: Boolean,
)

/** 주문 메일에서 읽은 품목 한 줄 */
data class OrderRow(
    val id: Long,
    /** 메일을 보낸 시각 */
    val sentAt: Long,
    val record: OrderRecord,
    val uploaded: Boolean,
)

/** 목록에 없지만 결제 알림처럼 보이는 카카오톡 발신자 */
data class Candidate(val sender: String, val count: Int)

/**
 * 폰 안의 저장소 (SQLite). 폰의 DB가 기준이고 Drive 파일은 여기서 다시 만들어 덮어쓴다.
 * 쓰기가 일어나면 changes 값이 올라가고, 화면은 그 값을 보고 다시 읽는다
 */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "notirelay.db", null, 5) {

    companion object {
        const val KIND_PAYMENT = "payment"
        const val KIND_LOG = "log"
        const val KIND_ORDER = "order"
        /** Drive meta 폴더의 파일 (dirty_days의 day 자리에 파일 이름을 둔다) */
        const val KIND_META = "meta"
        const val META_PAY_GROUPS = "pay_groups"
        private const val KV_PAY_GROUPS = "pay_groups"
        /** 자동 분류 키워드 ({"개인":["용돈"], ...}) */
        private const val KV_PAY_KEYWORDS = "pay_keywords"
        /** 키워드로 자동 분류한 출금처 목록 */
        private const val KV_PAY_GROUPS_AUTO = "pay_groups_auto"
        private val STRINGS = ListSerializer(String.serializer())
        /** 개인 용돈 키워드를 한 번 더했는지 */
        private const val KV_KW_MG_NAVERPAY = "kw_mg_naverpay"
        /** unknown 기록을 마지막으로 다시 읽은 파서 버전 */
        private const val KV_PARSER_VERSION = "parser_version"

        @Volatile
        private var instance: Db? = null

        fun get(ctx: Context): Db =
            instance ?: synchronized(this) { instance ?: Db(ctx.applicationContext).also { instance = it } }

        /** 쓰기가 일어날 때마다 올라가는 번호 */
        val changes = MutableStateFlow(0L)

        private fun touched() {
            changes.update { it + 1 }
        }

        /** 화면이 DB를 다시 읽게 한다 (오류 뒤 "다시 시도") */
        fun refresh() = touched()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE raw_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                received_at INTEGER NOT NULL,
                day TEXT NOT NULL,
                pkg TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                verdict TEXT NOT NULL,
                reason TEXT NOT NULL,
                src TEXT,
                hash TEXT NOT NULL,
                extras TEXT NOT NULL,
                record_json TEXT,
                keep_body INTEGER NOT NULL DEFAULT 1
            )""",
        )
        db.execSQL("CREATE INDEX raw_log_time ON raw_log(received_at)")
        db.execSQL("CREATE INDEX raw_log_hash ON raw_log(hash)")
        db.execSQL(
            """CREATE TABLE records (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                received_at INTEGER NOT NULL,
                day TEXT NOT NULL,
                src TEXT NOT NULL,
                type TEXT NOT NULL,
                json TEXT NOT NULL,
                uploaded INTEGER NOT NULL DEFAULT 0
            )""",
        )
        db.execSQL("CREATE INDEX records_day ON records(day)")
        db.execSQL(
            """CREATE TABLE targets (
                id TEXT PRIMARY KEY,
                kind TEXT NOT NULL,
                key TEXT NOT NULL,
                label TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                src TEXT NOT NULL DEFAULT '',
                position INTEGER NOT NULL DEFAULT 0
            )""",
        )
        // 다시 올려야 하는 날짜 (종류별)
        db.execSQL("CREATE TABLE dirty_days (kind TEXT NOT NULL, day TEXT NOT NULL, PRIMARY KEY (kind, day))")
        createKv(db)
        createMail(db)
    }

    /** 주문 메일: 이미 읽은 메일 목록과 거기서 뽑은 주문 품목 */
    private fun createMail(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS mail_seen (
                message_id TEXT PRIMARY KEY,
                provider TEXT NOT NULL,
                at INTEGER NOT NULL,
                src TEXT NOT NULL,
                items INTEGER NOT NULL
            )""",
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS orders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                message_id TEXT NOT NULL,
                at INTEGER NOT NULL,
                day TEXT NOT NULL,
                src TEXT NOT NULL,
                json TEXT NOT NULL,
                uploaded INTEGER NOT NULL DEFAULT 0
            )""",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS orders_day ON orders(day)")
    }

    /** 작은 값 보관 (Drive 폴더·파일 id 등) */
    private fun createKv(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 2: Drive 업로드용 kv 표 추가
        if (oldVersion < 2) createKv(db)
        // 3: 주문 메일 표 추가
        if (oldVersion < 3) createMail(db)
        // 4: 결제수단·출금처 칸을 이미 저장한 기록에 채우고, 결제 앱이 아닌 앱의 기록을 지운다
        if (oldVersion < 4) backfillPayFrom(db)
        // 5: 기록 표는 그대로. unknown 다시 읽기는 onOpen의 파서 버전 확인으로 옮겼다
    }

    /**
     * unknown 기록을 지금 파서로 다시 읽는다. 원본 로그(제목 + 본문)가 있으면 그것으로, 없으면 기록에 남은 원문으로.
     * 원본 로그는 기록과 같은 수신 시각·출처로 찾는다 (로그 보관 기간 90일 안의 것만). 바뀐 기록만 고치고 그날 파일을 다시 올린다
     */
    private fun reparseUnknown(db: SQLiteDatabase): Int {
        val fixed = ArrayList<Triple<Long, String, PaymentRecord>>()
        db.rawQuery("SELECT id, received_at, day, src, json FROM records WHERE type = ?", arrayOf(RecordType.UNKNOWN)).use { c ->
            while (c.moveToNext()) {
                val receivedAt = c.getLong(1)
                val src = c.getString(3)
                val old = c.getString(4)
                val fromLog = db.rawQuery(
                    "SELECT pkg, title, body FROM raw_log WHERE received_at = ? AND src = ? AND keep_body = 1 ORDER BY id LIMIT 1",
                    arrayOf(receivedAt.toString(), src),
                ).use { l ->
                    if (l.moveToFirst()) Incoming(pkg = l.getString(0), title = l.getString(1), text = l.getString(2), postTime = receivedAt) else null
                }
                val n = fromLog ?: run {
                    val raw = runCatching { Jsonl.decode(old) }.getOrNull()?.raw ?: return@run null
                    Incoming(pkg = src, title = "", text = raw, postTime = receivedAt)
                } ?: continue
                val r = Parsers.toRecord(n, src)
                if (Jsonl.encode(r) != old) fixed += Triple(c.getLong(0), c.getString(2), r)
            }
        }
        for ((id, day, r) in fixed) {
            db.update(
                "records",
                ContentValues().apply {
                    put("type", r.type)
                    put("json", Jsonl.encode(r))
                },
                "id = ?", arrayOf(id.toString()),
            )
            db.insertWithOnConflict(
                "dirty_days", null,
                ContentValues().apply {
                    put("kind", KIND_PAYMENT)
                    put("day", day)
                },
                SQLiteDatabase.CONFLICT_IGNORE,
            )
        }
        return fixed.size
    }

    /** 기록에 나온 출금처 (중복 없이) */
    private fun allPayFroms(db: SQLiteDatabase): Set<String> {
        val out = HashSet<String>()
        db.rawQuery("SELECT json FROM records WHERE json LIKE ?", arrayOf("%\"pay_from\"%")).use { c ->
            while (c.moveToNext()) runCatching { Jsonl.decode(c.getString(0)).payFrom }.getOrNull()?.let(out::add)
        }
        return out
    }

    private fun kvOn(db: SQLiteDatabase, key: String): String? =
        db.rawQuery("SELECT v FROM kv WHERE k = ?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun putKvOn(db: SQLiteDatabase, key: String, value: String) {
        db.insertWithOnConflict(
            "kv", null,
            ContentValues().apply {
                put("k", key)
                put("v", value)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    /** 키워드로 자동 분류한 출금처 목록 (사용자가 직접 고른 것과 구분해, 키워드가 바뀌면 다시 맞춘다) */
    private fun autoSet(db: SQLiteDatabase): MutableSet<String> =
        runCatching { Jsonl.json.decodeFromString(STRINGS, kvOn(db, KV_PAY_GROUPS_AUTO) ?: "[]") }.getOrDefault(emptyList()).toMutableSet()

    private fun saveAutoSet(db: SQLiteDatabase, set: Set<String>) =
        putKvOn(db, KV_PAY_GROUPS_AUTO, Jsonl.json.encodeToString(STRINGS, set.sorted()))

    /**
     * 0.1.15는 자동 분류를 따로 표시하지 않았다. 기본 키워드로 짐작한 값과 같은 분류는 자동으로 넣은 것으로 본다
     * (키워드를 지우면 함께 풀리게)
     */
    private fun markGuessedAsAuto(db: SQLiteDatabase) {
        if (kvOn(db, KV_PAY_GROUPS_AUTO) != null) return
        val groups = PayGroups.decode(kvOn(db, KV_PAY_GROUPS))
        saveAutoSet(db, groups.filter { (from, g) -> PayGroups.guess(from) == g }.keys)
    }

    /**
     * 0.1.17: 키워드를 이미 저장했으면 개인 용돈 키워드(새마을금고, 네이버페이)를 한 번만 더한다.
     * 저장한 적 없으면 기본값에 이미 들어 있다. 사용자가 나중에 지우면 다시 넣지 않는다
     */
    private fun addMgNaverpayKeywords(db: SQLiteDatabase) {
        if (kvOn(db, KV_KW_MG_NAVERPAY) != null) return
        kvOn(db, KV_PAY_KEYWORDS)?.let { saved ->
            putKvOn(db, KV_PAY_KEYWORDS, PayGroups.encodeKeywords(PayGroups.withMgNaverpay(PayGroups.decodeKeywords(saved))))
        }
        putKvOn(db, KV_KW_MG_NAVERPAY, "1")
    }

    /**
     * 키워드로 출금처 분류를 맞춘다. 사용자가 직접 고른 분류는 건드리지 않는다.
     * 분류가 없던 출금처는 키워드에 맞으면 분류를 넣고, 자동으로 넣었던 출금처는 키워드가 바뀌면 다시 맞춘다(맞는 게 없으면 미분류).
     * 바뀌면 Drive의 pay_groups.json을 다시 올린다
     */
    private fun guessGroups(db: SQLiteDatabase, froms: Collection<String>) {
        if (froms.isEmpty()) return
        val groups = PayGroups.decode(kvOn(db, KV_PAY_GROUPS)).toMutableMap()
        val keywords = PayGroups.decodeKeywords(kvOn(db, KV_PAY_KEYWORDS))
        val auto = autoSet(db)
        var changed = false
        for (from in froms.toSet()) {
            val manual = from in groups && from !in auto
            if (manual) continue
            val guess = PayGroups.guess(from, keywords)
            if (guess == groups[from]) continue
            if (guess == null) {
                groups.remove(from)
                auto.remove(from)
            } else {
                groups[from] = guess
                auto.add(from)
            }
            changed = true
        }
        if (!changed) return
        putKvOn(db, KV_PAY_GROUPS, PayGroups.encode(groups))
        saveAutoSet(db, auto)
        db.insertWithOnConflict(
            "dirty_days", null,
            ContentValues().apply {
                put("kind", KIND_META)
                put("day", META_PAY_GROUPS)
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
    }

    /** 이미 저장된 기록 중 같은 결제를 알린 줄을 먼저 받은 줄 하나로 합친다 */
    private fun dedupeAll(db: SQLiteDatabase) {
        data class Row(val id: Long, val at: Long, val day: String, var r: PaymentRecord, var gone: Boolean = false, var changed: Boolean = false)
        val rows = ArrayList<Row>()
        db.rawQuery(
            "SELECT id, received_at, day, json FROM records WHERE type IN (?, ?) ORDER BY received_at, id",
            arrayOf(RecordType.APPROVAL, RecordType.CANCEL),
        ).use { c ->
            while (c.moveToNext()) {
                val r = runCatching { Jsonl.decode(c.getString(3)) }.getOrNull() ?: continue
                rows += Row(c.getLong(0), c.getLong(1), c.getString(2), r)
            }
        }
        for (i in rows.indices) {
            val keep = rows[i]
            if (keep.gone) continue
            var j = i + 1
            while (j < rows.size && rows[j].at - keep.at <= Dedupe.WINDOW_MS) {
                val other = rows[j]
                if (!other.gone && Dedupe.same(keep.r, other.r, other.at - keep.at)) {
                    keep.r = Dedupe.merge(keep.r, other.r)
                    keep.changed = true
                    other.gone = true
                }
                j++
            }
        }
        for (row in rows) {
            when {
                row.gone -> db.delete("records", "id = ?", arrayOf(row.id.toString()))
                row.changed -> db.update(
                    "records",
                    ContentValues().apply {
                        put("json", Jsonl.encode(row.r))
                        put("uploaded", 0)
                    },
                    "id = ?", arrayOf(row.id.toString()),
                )
                else -> continue
            }
            db.insertWithOnConflict(
                "dirty_days", null,
                ContentValues().apply {
                    put("kind", KIND_PAYMENT)
                    put("day", row.day)
                },
                SQLiteDatabase.CONFLICT_IGNORE,
            )
        }
    }

    /** 0.1.10 이전에 저장한 기록 손보기. 바뀐 날짜는 Drive 파일을 다시 올린다 */
    private fun backfillPayFrom(db: SQLiteDatabase) {
        fun dirty(kind: String, day: String) = db.insertWithOnConflict(
            "dirty_days", null,
            ContentValues().apply {
                put("kind", kind)
                put("day", day)
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
        // 삼성카드: 카드 끝 4자리로 출금처를 채운다
        db.rawQuery("SELECT id, day, json FROM records WHERE src = ?", arrayOf(DefaultTargets.SRC_SAMSUNGCARD)).use { c ->
            while (c.moveToNext()) {
                val r = runCatching { Jsonl.decode(c.getString(2)) }.getOrNull() ?: continue
                val last4 = r.cardLast4 ?: continue
                if (r.payFrom != null) continue
                val fixed = r.copy(payMethod = "카드", payFrom = "삼성카드 $last4")
                db.update("records", ContentValues().apply { put("json", Jsonl.encode(fixed)) }, "id = ?", arrayOf(c.getLong(0).toString()))
                dirty(KIND_PAYMENT, c.getString(1))
            }
        }
        // 쿠팡 주문: 결제수단 줄에서 카드 이름이나 은행 이름을 출금처로
        db.rawQuery("SELECT id, day, json FROM orders WHERE src = 'coupang'", null).use { c ->
            while (c.moveToNext()) {
                val r = runCatching { OrderJsonl.decode(c.getString(2)) }.getOrNull() ?: continue
                if (r.payFrom != null) continue
                val from = r.payMethod?.takeIf { !it.contains(", ") }?.let(MailParsers::coupangPayFrom) ?: continue
                db.update("orders", ContentValues().apply { put("json", OrderJsonl.encode(r.copy(payFrom = from))) }, "id = ?", arrayOf(c.getLong(0).toString()))
                dirty(KIND_ORDER, c.getString(1))
            }
        }
        // 결제 알림을 보내지 않는 앱(AI 비서, 메신저, 메일 앱)에서 잘못 저장된 기록
        for (pkg in CollectRules.NOT_PAYMENT_APPS) {
            val days = ArrayList<String>()
            db.rawQuery("SELECT DISTINCT day FROM records WHERE src = ?", arrayOf(pkg)).use { c -> while (c.moveToNext()) days += c.getString(0) }
            if (days.isEmpty()) continue
            db.delete("records", "src = ?", arrayOf(pkg))
            days.forEach { dirty(KIND_PAYMENT, it) }
        }
    }

    override fun onOpen(db: SQLiteDatabase) {
        // 기본 수집 대상 채우기. 이미 있는 줄(사용자가 켜고 끈 값)은 건드리지 않는다
        if (db.isReadOnly) return
        DefaultTargets.all.forEachIndexed { i, t ->
            db.insertWithOnConflict("targets", null, targetValues(t, i), SQLiteDatabase.CONFLICT_IGNORE)
        }
        // 파서가 바뀐 뒤 처음 열 때 unknown 기록을 다시 읽는다 (DB 버전을 올리지 않아도 되게)
        val parserVersion = Parsers.VERSION.toString()
        val seen = db.rawQuery("SELECT v FROM kv WHERE k = ?", arrayOf(KV_PARSER_VERSION)).use { if (it.moveToFirst()) it.getString(0) else null }
        if (seen != parserVersion) {
            db.beginTransaction()
            try {
                reparseUnknown(db)
                dedupeAll(db)
                markGuessedAsAuto(db)
                addMgNaverpayKeywords(db)
                guessGroups(db, allPayFroms(db))
                db.insertWithOnConflict(
                    "kv", null,
                    ContentValues().apply {
                        put("k", KV_PARSER_VERSION)
                        put("v", parserVersion)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    private fun targetValues(t: Target, position: Int) = ContentValues().apply {
        put("id", t.id)
        put("kind", t.kind.name)
        put("key", t.key)
        put("label", t.label)
        put("enabled", if (t.enabled) 1 else 0)
        put("src", t.src)
        put("position", position)
    }

    private inline fun <T> query(sql: String, vararg args: String, read: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args).use { c ->
            val out = ArrayList<T>(c.count)
            while (c.moveToNext()) out += read(c)
            out
        }

    private fun count(sql: String, vararg args: String): Int =
        readableDatabase.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    // ---------- 수집 대상 ----------

    fun targets(): List<Target> = query("SELECT kind, key, label, enabled, src FROM targets ORDER BY position, label") { c ->
        Target(TargetKind.valueOf(c.getString(0)), c.getString(1), c.getString(2), c.getInt(3) == 1, c.getString(4))
    }

    fun setTargetEnabled(id: String, enabled: Boolean) {
        writableDatabase.update("targets", ContentValues().apply { put("enabled", if (enabled) 1 else 0) }, "id = ?", arrayOf(id))
        touched()
    }

    /** 수집 대상 추가. 이미 있으면 켜기만 한다 */
    fun addTarget(t: Target) {
        val db = writableDatabase
        val position = count("SELECT COALESCE(MAX(position), 0) + 1 FROM targets")
        val inserted = db.insertWithOnConflict("targets", null, targetValues(t, position), SQLiteDatabase.CONFLICT_IGNORE)
        if (inserted == -1L) setTargetEnabled(t.id, true) else touched()
    }

    // ---------- 원본 로그 ----------

    /** 같은 내용의 알림이 since 이후에 몇 번 들어왔는지 (알림이 다시 올라올 때 중복 제거) */
    fun recentLogCount(hash: String, since: Long): Int =
        count("SELECT COUNT(*) FROM raw_log WHERE hash = ? AND received_at >= ?", hash, since.toString())

    fun insertLog(
        receivedAt: Long,
        day: String,
        pkg: String,
        title: String,
        body: String,
        verdict: Verdict,
        reason: String,
        src: String?,
        hash: String,
        extras: String,
        recordJson: String?,
        keepBody: Boolean,
    ): Long {
        val id = writableDatabase.insert(
            "raw_log", null,
            ContentValues().apply {
                put("received_at", receivedAt)
                put("day", day)
                put("pkg", pkg)
                put("title", title)
                put("body", body)
                put("verdict", verdict.name)
                put("reason", reason)
                put("src", src)
                put("hash", hash)
                put("extras", extras)
                put("record_json", recordJson)
                put("keep_body", if (keepBody) 1 else 0)
            },
        )
        touched()
        return id
    }

    private fun readLog(c: Cursor) = LogRow(
        id = c.getLong(0),
        receivedAt = c.getLong(1),
        pkg = c.getString(2),
        title = c.getString(3),
        body = c.getString(4),
        verdict = Verdict.valueOf(c.getString(5)),
        reason = c.getString(6),
        src = c.getString(7),
        extras = c.getString(8),
        recordJson = c.getString(9),
    )

    private val logColumns = "id, received_at, pkg, title, body, verdict, reason, src, extras, record_json"

    /** 최근 로그 (판정으로 거르기, null이면 전체) */
    fun logs(verdict: Verdict?, limit: Int = 300): List<LogRow> =
        if (verdict == null) query("SELECT $logColumns FROM raw_log ORDER BY received_at DESC, id DESC LIMIT $limit", read = ::readLog)
        else query("SELECT $logColumns FROM raw_log WHERE verdict = ? ORDER BY received_at DESC, id DESC LIMIT $limit", verdict.name, read = ::readLog)

    /** Drive log/에 올릴 그날의 로그: 기록되지 않은 알림 중 본문을 남긴 것만 (메신저 개인 대화 제외) */
    fun logsForUpload(day: String): List<LogRow> =
        query("SELECT $logColumns FROM raw_log WHERE day = ? AND verdict != 'SAVE' AND keep_body = 1 ORDER BY received_at, id", day, read = ::readLog)

    /** 목록에 없는 카카오톡 발신자 중 결제 알림처럼 보인 것 */
    fun candidates(since: Long): List<Candidate> = query(
        """SELECT title, COUNT(*) FROM raw_log
           WHERE verdict = 'CANDIDATE' AND keep_body = 0 AND received_at >= ?
           GROUP BY title ORDER BY COUNT(*) DESC LIMIT 20""",
        since.toString(),
    ) { c -> Candidate(c.getString(0), c.getInt(1)) }

    /** 오래된 로그 지우기 (보관 기간 지난 것) */
    fun pruneLogs(before: Long) {
        writableDatabase.delete("raw_log", "received_at < ?", arrayOf(before.toString()))
    }

    // ---------- 결제 기록 ----------

    fun insertRecord(receivedAt: Long, day: String, record: PaymentRecord): Long {
        val id = writableDatabase.insert(
            "records", null,
            ContentValues().apply {
                put("received_at", receivedAt)
                put("day", day)
                put("src", record.src)
                put("type", record.type)
                put("json", Jsonl.encode(record))
            },
        )
        markDirty(KIND_PAYMENT, day)
        record.payFrom?.let { guessGroups(writableDatabase, listOf(it)) }
        touched()
        return id
    }

    /**
     * 다른 앱이 이미 알린 같은 결제가 있으면 그 줄에 합치고 true. 없으면 false (새 줄로 저장해야 함).
     * 받은 시각 앞뒤 3분 안의 승인·취소 기록에서 찾는다
     */
    fun mergeIntoDuplicate(receivedAt: Long, record: PaymentRecord): Boolean {
        val db = writableDatabase
        val found = db.rawQuery(
            "SELECT id, received_at, day, json FROM records WHERE received_at BETWEEN ? AND ? AND type = ? ORDER BY received_at, id",
            arrayOf((receivedAt - Dedupe.WINDOW_MS).toString(), (receivedAt + Dedupe.WINDOW_MS).toString(), record.type),
        ).use { c ->
            var hit: Triple<Long, String, PaymentRecord>? = null
            while (hit == null && c.moveToNext()) {
                val old = runCatching { Jsonl.decode(c.getString(3)) }.getOrNull() ?: continue
                if (Dedupe.same(old, record, receivedAt - c.getLong(1))) hit = Triple(c.getLong(0), c.getString(2), old)
            }
            hit
        } ?: return false
        val (id, day, old) = found
        db.update(
            "records",
            ContentValues().apply {
                put("json", Jsonl.encode(Dedupe.merge(old, record)))
                put("uploaded", 0)
            },
            "id = ?", arrayOf(id.toString()),
        )
        markDirty(KIND_PAYMENT, day)
        record.payFrom?.let { guessGroups(db, listOf(it)) }
        touched()
        return true
    }

    /** 기간(알림을 받은 날 기준, 양 끝 포함) 안의 결제 기록 */
    fun recordsBetween(fromDay: String, toDay: String): List<PaymentRecord> =
        query("SELECT json FROM records WHERE day BETWEEN ? AND ?", fromDay, toDay) { c -> c.getString(0) }
            .mapNotNull { runCatching { Jsonl.decode(it) }.getOrNull() }

    /** 그날(알림을 받은 날) 기록, 최근 것부터 */
    fun records(day: String): List<RecordRow> =
        query("SELECT id, received_at, day, json, uploaded FROM records WHERE day = ? ORDER BY received_at DESC, id DESC", day) { c ->
            RecordRow(c.getLong(0), c.getLong(1), c.getString(2), Jsonl.decode(c.getString(3)), c.getInt(4) == 1)
        }

    /** Drive 파일에 쓸 그날의 jsonl 줄들 (받은 순서). 첫 값은 줄의 id */
    fun recordLines(day: String): List<Pair<Long, String>> =
        query("SELECT id, json FROM records WHERE day = ? ORDER BY received_at, id", day) { c -> c.getLong(0) to c.getString(1) }

    /**
     * 그날 파일을 올린 뒤 부른다. 올린 줄(id가 maxId 이하)만 올림 표시를 하고,
     * 올리는 사이에 새 기록이 들어오지 않았을 때만 "다시 올릴 날짜"에서 뺀다
     */
    fun finishRecordUpload(day: String, maxId: Long) = finishUpload("records", KIND_PAYMENT, day, maxId)

    fun finishOrderUpload(day: String, maxId: Long) = finishUpload("orders", KIND_ORDER, day, maxId)

    private fun finishUpload(table: String, kind: String, day: String, maxId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.update(table, ContentValues().apply { put("uploaded", 1) }, "day = ? AND id <= ?", arrayOf(day, maxId.toString()))
            val left = db.rawQuery("SELECT COUNT(*) FROM $table WHERE day = ? AND uploaded = 0", arrayOf(day)).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            if (left == 0) db.delete("dirty_days", "kind = ? AND day = ?", arrayOf(kind, day))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        touched()
    }

    /** 그날 후보 로그 파일을 올린 뒤 부른다. 올리는 사이에 새 로그가 들어왔으면 다시 올릴 날짜로 남긴다 */
    fun finishLogUpload(day: String, maxId: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val newer = db.rawQuery(
                "SELECT COUNT(*) FROM raw_log WHERE day = ? AND verdict != 'SAVE' AND keep_body = 1 AND id > ?",
                arrayOf(day, maxId.toString()),
            ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
            if (newer == 0) db.delete("dirty_days", "kind = ? AND day = ?", arrayOf(KIND_LOG, day))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 아직 올리지 않은 기록 수 */
    fun pendingCount(): Int = count("SELECT COUNT(*) FROM records WHERE uploaded = 0")

    /** 그날 종류별 건수 */
    fun countsByType(day: String): Map<String, Int> =
        query("SELECT type, COUNT(*) FROM records WHERE day = ? GROUP BY type", day) { c -> c.getString(0) to c.getInt(1) }.toMap()

    /** 출처별 최근 건수 (수집 대상 화면) */
    fun countsBySrc(since: Long): Map<String, Int> =
        query("SELECT src, COUNT(*) FROM records WHERE received_at >= ? GROUP BY src", since.toString()) { c -> c.getString(0) to c.getInt(1) }.toMap()

    // ---------- 주문 메일 ----------

    /** 이미 읽은 메일인지 (Message-ID 기준) */
    fun mailSeen(messageId: String): Boolean = count("SELECT COUNT(*) FROM mail_seen WHERE message_id = ?", messageId) > 0

    /**
     * 메일 한 통의 결과를 저장한다. items가 비어 있으면 주문 메일인데 품목을 읽지 못한 것 (형식이 바뀜).
     * 품목의 날짜는 주문 시각(at)의 날짜를 쓴다
     */
    fun insertMail(messageId: String, provider: String, sentAt: Long, src: String, items: List<OrderRecord>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val added = db.insertWithOnConflict(
                "mail_seen", null,
                ContentValues().apply {
                    put("message_id", messageId)
                    put("provider", provider)
                    put("at", sentAt)
                    put("src", src)
                    put("items", items.size)
                },
                SQLiteDatabase.CONFLICT_IGNORE,
            )
            if (added != -1L) {
                for (item in items) {
                    val day = item.at.take(10)
                    db.insert(
                        "orders", null,
                        ContentValues().apply {
                            put("message_id", messageId)
                            put("at", sentAt)
                            put("day", day)
                            put("src", item.src)
                            put("json", OrderJsonl.encode(item))
                        },
                    )
                    db.insertWithOnConflict(
                        "dirty_days", null,
                        ContentValues().apply {
                            put("kind", KIND_ORDER)
                            put("day", day)
                        },
                        SQLiteDatabase.CONFLICT_IGNORE,
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        touched()
    }

    /** 그날 주문 품목, 최근 것부터 */
    fun orders(day: String): List<OrderRow> =
        query("SELECT id, at, json, uploaded FROM orders WHERE day = ? ORDER BY at DESC, id", day) { c ->
            OrderRow(c.getLong(0), c.getLong(1), OrderJsonl.decode(c.getString(2)), c.getInt(3) == 1)
        }

    /** Drive 파일에 쓸 그날의 주문 품목 줄들. 첫 값은 줄의 id */
    fun orderLines(day: String): List<Pair<Long, String>> =
        query("SELECT id, json FROM orders WHERE day = ? ORDER BY at, id", day) { c -> c.getLong(0) to c.getString(1) }

    /** 읽은 주문 메일 수와 그중 품목을 읽지 못한 메일 수 (주문 메일이 아니라서 건너뛴 것은 세지 않는다) */
    fun mailCounts(): Pair<Int, Int> =
        count("SELECT COUNT(*) FROM mail_seen WHERE src != 'skip'") to
            count("SELECT COUNT(*) FROM mail_seen WHERE src != 'skip' AND items = 0")

    // ---------- 다시 올릴 날짜 ----------

    fun markDirty(kind: String, day: String) {
        writableDatabase.insertWithOnConflict(
            "dirty_days", null,
            ContentValues().apply {
                put("kind", kind)
                put("day", day)
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        )
    }

    fun dirtyDays(kind: String): List<String> =
        query("SELECT day FROM dirty_days WHERE kind = ? ORDER BY day", kind) { c -> c.getString(0) }

    /** 다시 올려야 하는 파일 수 (결제 기록과 후보 로그 모두) */
    fun dirtyCount(): Int = count("SELECT COUNT(*) FROM dirty_days")

    fun clearDirty(kind: String, day: String) {
        writableDatabase.delete("dirty_days", "kind = ? AND day = ?", arrayOf(kind, day))
    }

    // ---------- 결제수단 분류 ----------

    /** 출금처 → 분류 (개인·생활비·특수) */
    fun payGroups(): Map<String, String> = PayGroups.decode(kv(KV_PAY_GROUPS))

    /** group이 null이면 분류를 지운다. Drive의 meta/pay_groups.json을 다시 올리도록 표시한다 */
    fun setPayGroup(payFrom: String, group: String?) {
        val db = writableDatabase
        val map = payGroups().toMutableMap()
        if (group == null) map.remove(payFrom) else map[payFrom] = group
        setKv(KV_PAY_GROUPS, PayGroups.encode(map))
        // 사용자가 직접 고른 분류: 키워드가 바뀌어도 다시 맞추지 않는다 (미분류로 되돌린 것은 다음 키워드 변경 때 다시 맞춘다)
        val auto = autoSet(db)
        if (auto.remove(payFrom)) saveAutoSet(db, auto)
        markDirty(KIND_META, META_PAY_GROUPS)
        touched()
    }

    /** 분류별 자동 분류 키워드 */
    fun payKeywords(): Map<String, List<String>> = PayGroups.decodeKeywords(kv(KV_PAY_KEYWORDS))

    /** 키워드를 저장하고, 기록에 나온 출금처의 자동 분류를 새 키워드로 다시 맞춘다 */
    fun setPayKeywords(keywords: Map<String, List<String>>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            putKvOn(db, KV_PAY_KEYWORDS, PayGroups.encodeKeywords(keywords))
            guessGroups(db, payFroms().map { it.first })
            // 키워드도 pay_groups.json에 함께 올린다
            markDirty(KIND_META, META_PAY_GROUPS)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        touched()
    }

    fun payGroupsJson(): String = PayGroups.encode(payGroups(), payKeywords())

    /** 기록과 주문 품목에 나온 출금처와 건수 (많은 순). 분류만 남은 출금처도 0건으로 넣는다 */
    fun payFroms(): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        val like = "%\"pay_from\"%"
        query("SELECT json FROM records WHERE json LIKE ?", like) { c -> c.getString(0) }
            .forEach { j -> runCatching { Jsonl.decode(j).payFrom }.getOrNull()?.let { counts.merge(it, 1) { a, b -> a + b } } }
        query("SELECT json FROM orders WHERE json LIKE ?", like) { c -> c.getString(0) }
            .forEach { j -> runCatching { OrderJsonl.decode(j).payFrom }.getOrNull()?.let { counts.merge(it, 1) { a, b -> a + b } } }
        payGroups().keys.forEach { counts.putIfAbsent(it, 0) }
        return counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value }
    }

    // ---------- 작은 값 ----------

    fun kv(key: String): String? =
        readableDatabase.rawQuery("SELECT v FROM kv WHERE k = ?", arrayOf(key)).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    fun setKv(key: String, value: String) {
        writableDatabase.insertWithOnConflict(
            "kv", null,
            ContentValues().apply {
                put("k", key)
                put("v", value)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun deleteKvPrefix(prefix: String) {
        writableDatabase.delete("kv", "k LIKE ?", arrayOf("$prefix%"))
    }
}
