package io.github.leepy0.notirelay.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeVisitor

/** 메일 한 통에서 파서가 보는 값 */
data class MailMessage(
    /** 보낸 사람 주소 */
    val from: String,
    val subject: String,
    /** 메일의 Date 헤더 (epoch 밀리초) */
    val sentAt: Long,
    /** HTML 본문. 없으면 일반 텍스트 본문 */
    val html: String?,
    val text: String?,
)

/**
 * Drive raw/order에 한 줄로 저장되는 주문 품목.
 * 받는 분 이름·연락처·주소와 메일 제목(이름이 들어 있다)은 담지 않는다
 */
@Serializable
data class OrderRecord(
    /** coupang, ssg, naverpay */
    val src: String,
    /** 주문 시각 (ISO-8601, +09:00). 본문에 없으면 메일을 보낸 시각 */
    val at: String,
    @SerialName("order_id") val orderId: String? = null,
    /** 상품명 (옵션 포함) */
    val item: String? = null,
    val qty: Int? = null,
    @SerialName("unit_price") val unitPrice: Long? = null,
    /** 이 품목의 구매금액 (원) */
    val amount: Long? = null,
    val seller: String? = null,
    /** 네이버페이 가맹점 */
    val merchant: String? = null,
    /** 주문 전체 결제금액 (원) */
    @SerialName("order_total") val orderTotal: Long? = null,
    @SerialName("pay_method") val payMethod: String? = null,
)

object OrderJsonl {
    fun encode(record: OrderRecord): String = Jsonl.json.encodeToString(OrderRecord.serializer(), record)
    fun decode(line: String): OrderRecord = Jsonl.json.decodeFromString(OrderRecord.serializer(), line)
}

/** 메일 본문을 파서가 다루기 쉬운 모양으로 바꾼 것 */
class MailBody(
    /** 표의 줄들: 안에 다른 표가 들어 있지 않은 tr만, 칸 글자 목록으로 */
    val rows: List<List<String>>,
    /** 본문을 줄 단위 글자로 (블록 요소마다 줄바꿈) */
    val lines: List<String>,
) {
    /** label이 들어 있는 줄이나 표 칸의 바로 다음 값 */
    fun valueOf(vararg labels: String): String? {
        for (label in labels) {
            // 표: [라벨, 값] 꼴의 줄
            rows.firstOrNull { it.size >= 2 && it[0].compact() == label.compact() && it[1].isNotBlank() }?.let { return it[1].trim() }
            // 줄: "라벨 값" 또는 "라벨 : 값", 값이 다음 줄에 있는 경우
            for ((i, line) in lines.withIndex()) {
                val c = line.compact()
                if (!c.startsWith(label.compact())) continue
                val tail = line.trim().removePrefixLoose(label)
                // "상품명"을 찾는데 "상품명세"처럼 더 긴 낱말이면 다른 라벨이다
                if (tail.isNotEmpty() && !tail.first().isWhitespace() && tail.first() != ':') continue
                val rest = tail.trimStart(':', ' ', '\u00a0').trim()
                if (rest.isNotEmpty()) return rest
                lines.drop(i + 1).firstOrNull { it.isNotBlank() }?.let { return it.trim() }
            }
        }
        return null
    }

    /** label 뒤에 처음 나오는 금액 */
    fun amountAfter(vararg labels: String): Long? {
        for (label in labels) {
            rows.firstOrNull { r -> r.isNotEmpty() && r[0].compact().startsWith(label.compact()) && r.drop(1).any(Amounts::hasAmount) }
                ?.let { r -> return r.drop(1).firstNotNullOfOrNull(Amounts::first) }
            for ((i, line) in lines.withIndex()) {
                if (!line.compact().contains(label.compact())) continue
                val after = line.substring(line.indexOf(label.first()).coerceAtLeast(0))
                Amounts.first(after.removePrefixLoose(label))?.let { return it }
                lines.drop(i + 1).take(3).firstNotNullOfOrNull(Amounts::first)?.let { return it }
            }
        }
        return null
    }

    companion object {
        private val BLOCKS = setOf("p", "div", "tr", "li", "br", "table", "h1", "h2", "h3", "h4", "h5", "td", "th", "dt", "dd", "section")

        fun of(msg: MailMessage): MailBody {
            val html = msg.html
            if (html.isNullOrBlank()) {
                return MailBody(emptyList(), msg.text.orEmpty().lines().map(::clean).filter { it.isNotEmpty() })
            }
            val doc = Jsoup.parse(html)
            doc.select("script, style, head").remove()

            val rows = doc.select("tr")
                .filter { tr -> tr.select("table").isEmpty() }
                .map { tr -> tr.children().filter { it.tagName() == "td" || it.tagName() == "th" }.map { clean(it.text()) } }
                .filter { cells -> cells.any { it.isNotEmpty() } }

            val out = StringBuilder()
            doc.body().traverse(object : NodeVisitor {
                override fun head(node: Node, depth: Int) {
                    if (node is TextNode) out.append(node.text())
                    else if (node is Element && node.tagName() in BLOCKS) out.append('\n')
                }

                override fun tail(node: Node, depth: Int) {
                    if (node is Element && node.tagName() in BLOCKS) out.append('\n')
                }
            })
            return MailBody(rows, out.lines().map(::clean).filter { it.isNotEmpty() })
        }

        /** 줄바꿈 없는 공백(nbsp)과 겹친 공백 정리 */
        private fun clean(s: String): String = s.replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()
    }
}

/** 공백을 모두 뺀 글자 (라벨 비교용: "총 결제 금액"과 "총 결제금액"을 같게 본다) */
internal fun String.compact(): String = filterNot { it.isWhitespace() || it == '\u00a0' }

/** 공백 차이를 무시하고 앞의 label을 떼어 낸다 */
internal fun String.removePrefixLoose(label: String): String {
    val want = label.compact()
    var taken = 0
    var i = 0
    while (i < length && taken < want.length) {
        val ch = this[i]
        if (ch.isWhitespace() || ch == '\u00a0') {
            i++
            continue
        }
        if (ch != want[taken]) return this
        taken++
        i++
    }
    return if (taken == want.length) substring(i) else this
}

/**
 * 주문 메일 파서. 보낸 곳을 모르거나 주문 메일이 아니면 null,
 * 주문 메일인데 품목을 못 읽었으면 빈 목록을 돌려준다 (형식이 바뀐 것: 화면에 알린다)
 */
object MailParsers {
    const val COUPANG = "noreply@e.coupang.com"
    const val NAVERPAY = "naverpayadmin_noreply@navercorp.com"
    const val SSG = "ssgadmin@ssg.com"

    /** 메일함에서 찾을 보낸 사람 주소 */
    val SENDERS = listOf(COUPANG, NAVERPAY, SSG)

    fun parse(msg: MailMessage): List<OrderRecord>? {
        val from = msg.from.lowercase()
        return when {
            from.contains(COUPANG) -> if (msg.subject.contains("주문하신 내역")) coupang(msg) else null
            from.contains(SSG) -> if (msg.subject.contains("주문하신 상품")) ssg(msg) else null
            from.contains(NAVERPAY) -> if (msg.subject.contains("결제하신 내역")) naverpay(msg) else null
            else -> null
        }
    }

    private val ORDER_ID = Regex("""주문\s*번호\s*:?\s*([0-9A-Za-z-]{8,})""")

    /** 쿠팡: 상품 표의 열 = 상품명 / 쿠팡가 / 수량 / 구매금액 / 판매자 */
    private fun coupang(msg: MailMessage): List<OrderRecord> {
        val body = MailBody.of(msg)
        val at = Times.iso(msg.sentAt)
        val total = body.amountAfter("총 결제금액", "총 결제 금액")
        val orderId = body.lines.firstNotNullOfOrNull { ORDER_ID.find(it)?.groupValues?.get(1) }

        val header = body.rows.indexOfFirst { r -> r.any { it.compact() == "상품명" } && r.any { it.compact() == "수량" } }
        if (header >= 0) {
            val h = body.rows[header].map { it.compact() }
            val nameAt = h.indexOf("상품명")
            val qtyAt = h.indexOf("수량")
            val priceAt = h.indexOfFirst { it == "쿠팡가" || it == "판매가" || it == "가격" }
            val amountAt = h.indexOfFirst { it == "구매금액" || it == "주문금액" }
            val sellerAt = h.indexOf("판매자")
            val items = body.rows.drop(header + 1).mapNotNull { r ->
                if (r.size != h.size) return@mapNotNull null
                val qty = r[qtyAt].filter(Char::isDigit).toIntOrNull() ?: return@mapNotNull null
                val name = r[nameAt].takeIf { it.isNotBlank() } ?: return@mapNotNull null
                OrderRecord(
                    src = "coupang", at = at, orderId = orderId, item = name, qty = qty,
                    unitPrice = r.getOrNull(priceAt)?.let(Amounts::first),
                    amount = r.getOrNull(amountAt)?.let(Amounts::first),
                    seller = r.getOrNull(sellerAt)?.takeIf { it.isNotBlank() },
                    orderTotal = total,
                )
            }
            if (items.isNotEmpty()) return items
        }

        // 표를 못 찾았을 때: "상품명 8,900원 1 8,900원 판매자" 꼴의 줄
        val flat = Regex("""^(.+?)\s+([\d,]+)\s?원\s+(\d+)\s+([\d,]+)\s?원\s+(.+)$""")
        return body.lines.mapNotNull { line ->
            val m = flat.find(line) ?: return@mapNotNull null
            OrderRecord(
                src = "coupang", at = at, orderId = orderId, item = m.groupValues[1].trim(),
                qty = m.groupValues[3].toIntOrNull(),
                unitPrice = Amounts.parse(m.groupValues[2]), amount = Amounts.parse(m.groupValues[4]),
                seller = m.groupValues[5].trim(), orderTotal = total,
            )
        }
    }

    private val SSG_QTY = Regex("""수량\s*:\s*(\d+)\s*개""")
    private val SSG_OPTION = Regex("""옵션\s*:\s*(.*?)\s*(?:수량\s*:|$)""")

    /** SSG.COM: 상품명 줄 다음에 "옵션 : ... 수량 : 1개" 줄. 상품별 가격은 없고 주문 전체 금액만 있다 */
    private fun ssg(msg: MailMessage): List<OrderRecord> {
        val body = MailBody.of(msg)
        val at = Times.iso(msg.sentAt)
        val total = body.amountAfter("총 결제금액", "총 결제 금액")
        val orderId = body.lines.firstNotNullOfOrNull { ORDER_ID.find(it)?.groupValues?.get(1) }

        val out = ArrayList<OrderRecord>()
        for ((i, line) in body.lines.withIndex()) {
            val qty = SSG_QTY.find(line) ?: continue
            // 상품명이 같은 줄 앞쪽에 붙어 있으면 그것을, 아니면 바로 앞 줄을 쓴다
            val head = line.substringBefore("옵션").substringBefore("수량").trim()
            val name = head.ifEmpty {
                body.lines.take(i).lastOrNull { !it.contains("수량") && !it.startsWith("옵션") }.orEmpty()
            }
            if (name.isEmpty()) continue
            val option = SSG_OPTION.find(line)?.groupValues?.get(1)?.trim().orEmpty()
            out += OrderRecord(
                src = "ssg", at = at, orderId = orderId,
                item = if (option.isEmpty() || option == "없음") name else "$name, $option",
                qty = qty.groupValues[1].toIntOrNull(), orderTotal = total,
            )
        }
        return out
    }

    private val NP_DATE = Regex("""(\d{4})\.(\d{1,2})\.(\d{1,2})\s+(\d{1,2}):(\d{2})""")

    /** 네이버페이 결제 내역: 가맹점과 금액. 온라인 주문이면 상품명이 함께 온다 */
    private fun naverpay(msg: MailMessage): List<OrderRecord> {
        val body = MailBody.of(msg)
        val merchant = body.valueOf("가맹점명", "가맹점", "판매자")
        val total = body.amountAfter("최종결제금액", "최종 결제금액", "총 결제 금액", "총 결제금액")
        if (merchant == null && total == null) return emptyList()

        val at = body.valueOf("결제일자", "결제일시")?.let { NP_DATE.find(it) }?.let { m ->
            val (y, mo, d, h, mi) = m.destructured
            runCatching { Times.iso(java.time.LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt())) }.getOrNull()
        } ?: Times.iso(msg.sentAt)

        return listOf(
            OrderRecord(
                src = "naverpay", at = at,
                orderId = body.valueOf("결제번호", "주문번호")?.takeWhile { !it.isWhitespace() },
                item = body.valueOf("상품명"),
                merchant = merchant, amount = total, orderTotal = total,
                payMethod = body.valueOf("결제수단"),
            ),
        )
    }
}
