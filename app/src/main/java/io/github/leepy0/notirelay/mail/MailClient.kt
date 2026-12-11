package io.github.leepy0.notirelay.mail

import android.content.Context
import com.sun.mail.imap.IMAPFolder
import io.github.leepy0.notirelay.core.MailMessage
import io.github.leepy0.notirelay.core.MailParsers
import io.github.leepy0.notirelay.data.SecureStore
import java.io.IOException
import java.util.Date
import java.util.Properties
import javax.mail.AuthenticationFailedException
import javax.mail.Folder
import javax.mail.Message
import javax.mail.MessagingException
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.Store
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage
import javax.mail.search.AndTerm
import javax.mail.search.ComparisonTerm
import javax.mail.search.FromStringTerm
import javax.mail.search.OrTerm
import javax.mail.search.ReceivedDateTerm
import javax.mail.search.SearchTerm

/** 주문 메일을 읽어 올 메일함 */
enum class MailProvider(
    val id: String,
    val label: String,
    val host: String,
    /** 아이디 입력 칸의 이름 */
    val userLabel: String,
    /** 앱 비밀번호를 만드는 곳 안내 */
    val help: String,
) {
    NAVER(
        "naver", "네이버 메일", "imap.naver.com", "네이버 아이디",
        "네이버 메일 환경설정에서 IMAP 사용을 켜고, 네이버 내정보 > 보안설정 > 2단계 인증 > 애플리케이션 비밀번호에서 만든 값을 넣습니다.",
    ),
    GMAIL(
        "gmail", "Gmail", "imap.gmail.com", "Gmail 주소",
        "Google 계정 > 보안 > 2단계 인증을 켠 뒤 \"앱 비밀번호\"에서 만든 16자리 값을 넣습니다.",
    ),
}

/** 메일함 로그인 값. 비밀번호는 앱 비밀번호만 쓴다 (계정 비밀번호가 아니다) */
class MailLogin(val user: String, val password: String)

/** 메일함 로그인 값 보관: 폰 안에 암호화해서만 둔다 */
object MailAccounts {
    private fun name(p: MailProvider) = "mail_${p.id}"

    fun get(ctx: Context, p: MailProvider): MailLogin? {
        val saved = SecureStore.read(ctx, name(p)) ?: return null
        val cut = saved.indexOf('\n')
        if (cut <= 0) return null
        return MailLogin(saved.substring(0, cut), saved.substring(cut + 1))
    }

    fun save(ctx: Context, p: MailProvider, login: MailLogin): Boolean =
        SecureStore.write(ctx, name(p), "${login.user}\n${login.password}")

    fun remove(ctx: Context, p: MailProvider) = SecureStore.delete(ctx, name(p))

    /** 화면 표시용 아이디 (비밀번호는 화면에 내보내지 않는다) */
    fun user(ctx: Context, p: MailProvider): String? = get(ctx, p)?.user
}

/** 메일함에서 가져온 메일 한 통 */
class FetchedMail(val messageId: String, val message: MailMessage)

class MailException(message: String) : IOException(message)

/** IMAP으로 주문 메일만 읽어 온다. 메일함은 읽기 전용으로 열고 아무것도 바꾸지 않는다 */
object MailClient {
    /** 이보다 큰 메일은 주문 메일이 아니라고 보고 건너뛴다 */
    private const val MAX_BYTES = 2 * 1024 * 1024

    private fun connect(p: MailProvider, login: MailLogin): Store {
        val props = Properties().apply {
            put("mail.store.protocol", "imaps")
            put("mail.imaps.host", p.host)
            put("mail.imaps.port", "993")
            put("mail.imaps.ssl.enable", "true")
            put("mail.imaps.connectiontimeout", "15000")
            put("mail.imaps.timeout", "30000")
        }
        val store = Session.getInstance(props).getStore("imaps")
        try {
            store.connect(p.host, 993, login.user, login.password)
        } catch (e: AuthenticationFailedException) {
            throw MailException("${p.label} 로그인에 실패했습니다. 아이디와 앱 비밀번호, IMAP 사용 설정을 확인해 주세요.")
        } catch (e: MessagingException) {
            throw MailException("${p.label} 서버에 연결하지 못했습니다. 네트워크를 확인해 주세요.")
        }
        return store
    }

    /** 로그인만 해 본다 (설정 화면의 연결 확인) */
    fun check(p: MailProvider, login: MailLogin) {
        connect(p, login).close()
    }

    /** since 이후에 받은 주문 메일. seen이 true를 돌려주는 메일(이미 읽은 것)은 본문을 받지 않는다 */
    fun fetch(p: MailProvider, login: MailLogin, since: Long, seen: (String) -> Boolean): List<FetchedMail> {
        val store = connect(p, login)
        try {
            val senders: Array<SearchTerm> = MailParsers.SENDERS.map { FromStringTerm(it) }.toTypedArray()
            val term = AndTerm(OrTerm(senders), ReceivedDateTerm(ComparisonTerm.GE, Date(since)))
            val out = ArrayList<FetchedMail>()
            val taken = HashSet<String>()
            for (folder in folders(p, store)) {
                try {
                    folder.open(Folder.READ_ONLY)
                    for (msg in folder.search(term)) {
                        val id = messageId(msg) ?: continue
                        if (!taken.add(id) || seen(id)) continue
                        if (msg.size > MAX_BYTES) continue
                        out += FetchedMail(id, read(msg))
                    }
                } catch (e: MessagingException) {
                    // 열 수 없는 폴더는 건너뛴다
                } finally {
                    runCatching { if (folder.isOpen) folder.close(false) }
                }
            }
            return out
        } catch (e: MessagingException) {
            throw MailException("${p.label}에서 메일을 읽는 중 연결이 끊겼습니다. 다음 확인 때 다시 시도합니다.")
        } finally {
            runCatching { store.close() }
        }
    }

    /**
     * 찾아볼 폴더. Gmail은 "전체보관함" 하나에 모든 메일이 있다.
     * 그 밖에는 스팸함을 뺀 모든 폴더를 본다 (자동 분류로 다른 폴더에 들어간 메일도 찾기 위해)
     */
    private fun folders(p: MailProvider, store: Store): List<Folder> {
        val all = runCatching { store.defaultFolder.list("*").toList() }.getOrDefault(emptyList())
        fun attrs(f: Folder): List<String> = runCatching { (f as? IMAPFolder)?.attributes?.toList() }.getOrNull().orEmpty()
        if (p == MailProvider.GMAIL) {
            all.firstOrNull { f -> attrs(f).any { it.equals("\\All", ignoreCase = true) } }?.let { return listOf(it) }
        }
        val usable = all.filter { f ->
            val a = attrs(f)
            val name = f.fullName.lowercase()
            a.none { it.equals("\\Junk", true) || it.equals("\\Noselect", true) || it.equals("\\All", true) } &&
                !name.contains("spam") && !name.contains("junk") && !name.contains("스팸") &&
                runCatching { (f.type and Folder.HOLDS_MESSAGES) != 0 }.getOrDefault(false)
        }
        return usable.ifEmpty { listOf(store.getFolder("INBOX")) }
    }

    private fun messageId(msg: Message): String? =
        (msg as? MimeMessage)?.messageID?.trim()?.takeIf { it.isNotEmpty() }

    private fun read(msg: Message): MailMessage {
        val bodies = arrayOfNulls<String>(2)
        collect(msg, bodies)
        return MailMessage(
            from = (msg.from?.firstOrNull() as? InternetAddress)?.address.orEmpty(),
            subject = msg.subject.orEmpty(),
            sentAt = (msg.sentDate ?: msg.receivedDate ?: Date()).time,
            html = bodies[0],
            text = bodies[1],
        )
    }

    /** 본문 조각에서 HTML과 일반 텍스트를 하나씩 찾는다 (첨부는 보지 않는다) */
    private fun collect(part: Part, out: Array<String?>) {
        when {
            part.isMimeType("text/html") -> if (out[0] == null) out[0] = part.content as? String
            part.isMimeType("text/plain") -> if (out[1] == null) out[1] = part.content as? String
            part.isMimeType("multipart/*") -> {
                val multi = part.content as? Multipart ?: return
                for (i in 0 until multi.count) collect(multi.getBodyPart(i), out)
            }
        }
    }
}
