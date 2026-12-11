package io.github.leepy0.notirelay.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** 주문 메일 파서 시험. 본문은 실제 메일의 구조만 따라 만든 가짜 자료다 */
class MailParsersTest {
    private val sent = LocalDateTime.of(2026, 12, 11, 19, 24).atZone(Times.SEOUL).toInstant().toEpochMilli()

    private fun mail(from: String, subject: String, html: String) = MailMessage(from, subject, sent, html, null)

    private val coupangHtml = """
        <html><head><style>td{color:red}</style></head><body>
        <table><tr><td>
          <table><tr><td>홍길동님, 주문해 주셔서 감사합니다.</td></tr></table>
          <table>
            <tr><th>구매 상세내역</th><th>쿠팡가</th><th>수량</th><th>구매금액</th><th>판매자</th></tr>
            <tr><td>접이식 거치대 6단 세트, 실버, 1세트</td><td>8,900원</td><td>1</td><td>8,900원</td><td>쿠팡(주)</td></tr>
            <tr><td>무선 충전 패드,&nbsp;블랙</td><td>12,500원</td><td>2</td><td>25,000원</td><td>가나상사</td></tr>
          </table>
          <table>
            <tr><td>받는 분</td><td>홍길동 / 010-0000-0000</td></tr>
            <tr><td>상품 가격</td><td>33,900원</td></tr>
            <tr><td>배송비</td><td>0원</td></tr>
            <tr><td>쿠페이(계좌이체) / 가나은행</td><td>33,900원</td></tr>
            <tr><td>총 결제금액</td><td>33,900원</td></tr>
          </table>
        </td></tr></table>
        </body></html>
    """.trimIndent()

    @Test
    fun `쿠팡 주문 메일은 상품 표의 줄마다 품목 하나`() {
        val items = MailParsers.parse(mail("쿠팡 <noreply@e.coupang.com>", "[쿠팡] 홍길동님 주문하신 내역을 확인해주세요.", coupangHtml))!!
        assertEquals(2, items.size)
        val first = items[0]
        assertEquals("coupang", first.src)
        assertEquals("접이식 거치대 6단 세트, 실버, 1세트", first.item)
        assertEquals(1, first.qty)
        assertEquals(8900L, first.unitPrice)
        assertEquals(8900L, first.amount)
        assertEquals("쿠팡(주)", first.seller)
        assertEquals(33900L, first.orderTotal)
        assertEquals("쿠페이(계좌이체) / 가나은행", first.payMethod)
        assertEquals("2026-12-11T19:24:00+09:00", first.at)
        assertEquals("무선 충전 패드, 블랙", items[1].item)
        assertEquals(2, items[1].qty)
        assertEquals(25000L, items[1].amount)
    }

    @Test
    fun `받는 분 이름과 연락처는 기록에 들어가지 않는다`() {
        val items = MailParsers.parse(mail("noreply@e.coupang.com", "[쿠팡] 홍길동님 주문하신 내역을 확인해주세요.", coupangHtml))!!
        for (item in items) {
            val line = OrderJsonl.encode(item)
            assertTrue(!line.contains("홍길동") && !line.contains("010-0000-0000"))
        }
    }

    @Test
    fun `쿠팡의 결제 메일과 계정 안내 메일은 주문으로 보지 않는다`() {
        assertNull(MailParsers.parse(mail("noreply@e.coupang.com", "쿠팡(주)에서 결제하신 내역입니다.", coupangHtml)))
        assertNull(MailParsers.parse(mail("noreply@coupang.com", "[쿠팡] 간편 로그인 계정이 등록되었습니다.", "<p>안내</p>")))
    }

    @Test
    fun `쿠팡 표가 없으면 줄 글자에서 품목을 찾는다`() {
        val text = MailMessage(
            "noreply@e.coupang.com", "[쿠팡] 홍길동님 주문하신 내역을 확인해주세요.", sent, null,
            "상품명 쿠팡가 수량 구매금액 판매자\n접이식 거치대 6단 세트, 실버, 1세트 8,900원 1 8,900원 쿠팡(주)\n총 결제금액 8,900원",
        )
        val items = MailParsers.parse(text)!!
        assertEquals(1, items.size)
        assertEquals("접이식 거치대 6단 세트, 실버, 1세트", items[0].item)
        assertEquals(8900L, items[0].orderTotal)
    }

    @Test
    fun `형식이 바뀐 쿠팡 주문 메일은 빈 목록`() {
        val items = MailParsers.parse(mail("noreply@e.coupang.com", "[쿠팡] 홍길동님 주문하신 내역을 확인해주세요.", "<p>주문이 접수되었습니다.</p>"))
        assertEquals(emptyList<OrderRecord>(), items)
    }

    @Test
    fun `SSG 주문 메일은 상품명과 옵션 수량 줄을 묶는다`() {
        val html = """
            <div>홍길동 고객님께서 주문하신 상품내역입니다.</div>
            <div>주문일 2025년 11월 02일(일)</div>
            <div>주문번호 │ 202511027D4EBB</div>
            <div>홍길동 / 010-0000-0000</div>
            <div>[집] 서울특별시 가나구 다라로</div>
            <ul>
              <li><p>쓱배송 · 이마트</p><p>[가나식품] 유기농 두부 300g</p><p>옵션 : 없음 수량 : 2개</p></li>
              <li><p>[다라] 키친타월 6롤</p><p>옵션 : 150매</p><p>수량 : 1개</p></li>
            </ul>
            <div>총 결제금액 <b>0원</b></div>
        """.trimIndent()
        val items = MailParsers.parse(mail("ssgadmin@ssg.com", "[SSG.COM] 홍길동 고객님께서 주문하신 상품내역입니다.", html))!!
        assertEquals(2, items.size)
        assertEquals("ssg", items[0].src)
        assertEquals("[가나식품] 유기농 두부 300g", items[0].item)
        assertEquals(2, items[0].qty)
        assertEquals("202511027D4EBB", items[0].orderId)
        assertEquals(0L, items[0].orderTotal)
        assertEquals("이마트", items[0].seller)
        assertEquals("[다라] 키친타월 6롤, 150매", items[1].item)
        assertEquals(1, items[1].qty)
        for (item in items) assertTrue(!OrderJsonl.encode(item).contains("홍길동") && !OrderJsonl.encode(item).contains("가나구"))
    }

    @Test
    fun `네이버페이 온라인 주문은 주문상품 묶음마다 품목 하나`() {
        val html = """
            <table><tr><td>
              <table>
                <tr><td>고객명</td><td>홍*동님</td></tr>
                <tr><td>주문번호</td><td><a href="#">2026120812345678</a></td></tr>
                <tr><td>주문일자</td><td>2026.12.08</td></tr>
              </table>
              <table><tr><td>결제상세</td></tr><tr><td>
                <table>
                  <tr><td>주문금액</td><td><span>32,800</span>원</td></tr>
                  <tr><td colspan="2"></td></tr>
                  <tr><td>네이버페이 머니 사용</td><td><span>4,583</span>원</td></tr>
                  <tr><td>후불결제</td><td><span>28,217</span>원</td></tr>
                </table>
              </td></tr></table>
              <table><tr><td>배송정보</td></tr><tr><td>
                <table>
                  <tr><td>수령인</td><td>홍*동</td></tr>
                  <tr><td>연락처</td><td>010-0***-0***</td></tr>
                  <tr><td>배송지</td><td>01234<br>서울특별시 가나구 다** **</td></tr>
                  <tr><td>배송메모</td><td></td></tr>
                </table>
              </td></tr></table>
              <table><tr><td>주문상품</td></tr><tr><td>
                <table>
                  <tr><td><a href="#"><img alt="상품이미지"></a></td><td>
                    <table><tr><td>면 양말 4켤레 세트</td></tr><tr><td>옵션 : 선택=4켤레, 사이즈=S</td></tr></table>
                  </td></tr>
                  <tr><td>주문금액</td><td><span> 29,800</span>원</td></tr>
                  <tr><td>수량</td><td><span> 1</span></td></tr>
                  <tr><td>배송정보</td><td>3,000원(택배,등기,소포 / 선결제)</td></tr>
                  <tr><td colspan="2">가나상점 | 사업자명 : 주식회사 가나 | <br> 대표자명 : 김대표 대표전화 : 02-000-0000</td></tr>
                  <tr><td colspan="2"><a href="#">쇼핑몰 구매 약관 보기 &gt;</a></td></tr>
                </table>
              </td></tr></table>
              <table>
                <tr><td>상품금액</td><td><span>29,800</span>원</td></tr>
                <tr><td>배송비</td><td><span>+3,000</span>원</td></tr>
                <tr><td>쿠폰할인</td><td><span>0</span>원</td></tr>
                <tr><td>주문금액</td><td><span>32,800</span>원</td></tr>
              </table>
            </td></tr></table>
        """.trimIndent()
        val items = MailParsers.parse(mail("naverpayadmin_noreply@navercorp.com", "[네이버페이] 결제하신 내역을 안내해드립니다.", html))!!
        assertEquals(1, items.size)
        val r = items[0]
        assertEquals("naverpay", r.src)
        assertEquals("면 양말 4켤레 세트, 선택=4켤레, 사이즈=S", r.item)
        assertEquals(1, r.qty)
        assertEquals(29800L, r.amount)
        assertEquals(32800L, r.orderTotal)
        assertEquals("2026120812345678", r.orderId)
        assertEquals("가나상점", r.seller)
        assertEquals("네이버페이 머니 사용 4,583원, 후불결제 28,217원", r.payMethod)
        val line = OrderJsonl.encode(r)
        assertTrue(!line.contains("홍*동") && !line.contains("가나구") && !line.contains("김대표"))
    }

    @Test
    fun `네이버페이 결제 내역은 가맹점과 금액 한 건`() {
        val html = """
            <table>
              <tr><th>결제번호</th><td>20261211NP1234567890</td></tr>
              <tr><th>결제일자</th><td>2026.12.11 19:24</td></tr>
              <tr><th>가맹점명</th><td>동네빵집</td></tr>
              <tr><th>상품금액</th><td>6,500원</td></tr>
              <tr><th>결제수단</th><td>카드 간편결제</td></tr>
              <tr><th>최종결제금액</th><td>6,500원</td></tr>
            </table>
        """.trimIndent()
        val items = MailParsers.parse(mail("naverpayadmin_noreply@navercorp.com", "[네이버페이] 결제하신 내역을 안내해드립니다.", html))!!
        assertEquals(1, items.size)
        val r = items[0]
        assertEquals("naverpay", r.src)
        assertEquals("동네빵집", r.merchant)
        assertEquals(6500L, r.amount)
        assertEquals("20261211NP1234567890", r.orderId)
        assertEquals("카드 간편결제", r.payMethod)
        assertEquals("2026-12-11T19:24:00+09:00", r.at)
        assertNull(r.item)
    }

    @Test
    fun `네이버페이 온라인 주문이면 상품명도 담는다`() {
        val html = """
            <div>결제일자 : 2026.12.10 08:05</div>
            <div>가맹점명 : 가나스토어</div>
            <div>상품명</div><div>핸드크림 50ml 외 1건</div>
            <div>총 결제 금액</div><div>18,000원</div>
        """.trimIndent()
        val r = MailParsers.parse(mail("naverpayadmin_noreply@navercorp.com", "[네이버페이] 결제하신 내역을 안내해드립니다.", html))!!.single()
        assertEquals("가나스토어", r.merchant)
        assertEquals("핸드크림 50ml 외 1건", r.item)
        assertEquals(18000L, r.amount)
        assertEquals("2026-12-10T08:05:00+09:00", r.at)
    }

    @Test
    fun `모르는 보낸 사람은 null`() {
        assertNull(MailParsers.parse(mail("news@example.com", "주문하신 내역", "<p>12,000원</p>")))
    }
}
