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
        assertEquals("가나은행", first.payFrom)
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

    /**
     * 실제 쿠팡 메일 구조 (2026-12 확인): 배송 묶음마다 제목 줄이 thead에 있는 상품 표,
     * 칸 안의 span·strong, 결제 정보 표 두 개, 받으시는 분 표, 주문번호는 링크에만 있다
     */
    private val coupangRealHtml = """
        <html><body>
        <table><tbody><tr><td><table><tbody>
          <tr><td><a href="https://link.coupang.com/re/HOME">쿠팡</a></td></tr>
          <tr><td><table><tbody><tr><td>
            <h1>구매하신 내역을 확인해 주세요!</h1>
            <span>홍*동, 님, 쿠팡에서 주문하신 구매내역을 안내드립니다.</span>
          </td></tr></tbody></table>
          <table><tbody><tr><td>
            <table><tbody>
              <tr><td colspan="2">로켓배송 상품</td></tr>
              <tr><td>내일(화) 12/8 도착</td><td><a href="https://link.coupang.com/re/MYORDERDETAIL?pageKey=1234567890123">구매 상세정보 확인 &gt;</a></td></tr>
            </tbody></table>
            <table>
              <thead><tr><th>구매 상세내역</th><th>쿠팡가</th><th>수량</th><th>구매금액</th><th>판매자</th></tr></thead>
              <tbody><tr>
                <td><span> 접이식 거치대 6단 세트, 실버, 1세트 </span></td>
                <td> 8,900원 </td><td> 1 </td><td><strong>8,900원</strong></td><td> 쿠팡(주) </td>
              </tr></tbody>
            </table>
            <table><tbody>
              <tr><td colspan="2">판매자배송 상품</td></tr>
              <tr><td>12/10 도착 예정</td><td><a href="https://link.coupang.com/re/MYORDERDETAIL?pageKey=1234567890123">구매 상세정보 확인 &gt;</a></td></tr>
            </tbody></table>
            <table>
              <thead><tr><th>구매 상세내역</th><th>쿠팡가</th><th>수량</th><th>구매금액</th><th>판매자</th></tr></thead>
              <tbody>
                <tr><td><span>무선 충전 패드, 블랙</span></td><td>6,000원</td><td>2</td><td><strong>12,000원</strong></td><td>가나상사</td></tr>
                <tr><td><span>충전 케이블 1m</span></td><td>3,100원</td><td>1</td><td><strong>3,100원</strong></td><td>가나상사</td></tr>
              </tbody>
            </table>
            <table><tbody><tr><td>
              <div>결제 정보 </div>
              <table><tbody>
                <tr><td>상품 가격</td><td>24,000원</td></tr>
                <tr><td>배송비</td><td>0원</td></tr>
                <tr><td>즉시할인</td><td>-1,000원</td></tr>
              </tbody></table>
              <div></div>
              <table><tbody>
                <tr><td>쿠팡캐시</td><td>3,000원</td></tr>
                <tr><td>가나카드 / 일시불</td><td>20,000원</td></tr>
                <tr><td>총 결제금액</td><td>23,000원</td></tr>
              </tbody></table>
            </td></tr>
            <tr><td>
              <div>받으시는 분</div>
              <table><tbody>
                <tr><td>받으시는 분</td><td>홍*동</td></tr>
                <tr><td>연락처</td><td>+8210****0000</td></tr>
                <tr><td>주소</td><td><span>[000**] </span> 서울특별시 가나구 다라로 ***</td></tr>
              </tbody></table>
            </td></tr></tbody></table>
          </td></tr></tbody></table>
          <ul><li>자세한 구매내역은 <a href="https://link.coupang.com/re/MYCOUPANGORDER">마이쿠팡&gt;구매내역</a>에서 확인하실 수 있습니다.</li></ul>
          </td></tr>
        </tbody></table></td></tr></tbody></table>
        </body></html>
    """.trimIndent()

    @Test
    fun `쿠팡 실제 구조 - 배송 묶음이 여럿이면 모든 묶음의 품목을 한 번씩 읽는다`() {
        val items = MailParsers.parse(mail("noreply@e.coupang.com", "[쿠팡] 홍*동님 주문하신 내역을 확인해주세요.", coupangRealHtml))!!
        assertEquals(listOf("접이식 거치대 6단 세트, 실버, 1세트", "무선 충전 패드, 블랙", "충전 케이블 1m"), items.map { it.item })
        assertEquals(listOf(1, 2, 1), items.map { it.qty })
        assertEquals(listOf(8900L, 12000L, 3100L), items.map { it.amount })
        assertEquals(listOf("쿠팡(주)", "가나상사", "가나상사"), items.map { it.seller })
        for (item in items) {
            assertEquals("1234567890123", item.orderId)
            assertEquals(23000L, item.orderTotal)
            // 결제수단이 둘이면 금액을 붙여 이어 쓴다. 할인·배송비 줄은 결제수단이 아니다
            assertEquals("쿠팡캐시 3,000원, 가나카드 / 일시불 20,000원", item.payMethod)
            val line = OrderJsonl.encode(item)
            assertTrue(!line.contains("홍*동") && !line.contains("0000") && !line.contains("가나구"))
        }
    }

    /** 실제 SSG 메일 구조 (2025-11 확인): 상품명은 p 안의 링크, 옵션과 수량은 같은 div 안의 span 두 개 */
    @Test
    fun `SSG 실제 구조 - 옵션과 수량이 span으로 한 줄에 붙어 있다`() {
        val html = """
            <div>
            <table><tbody>
              <tr><td></td><td><a href="#"><img alt="SSG.COM"></a></td></tr>
              <tr><td><strong>홍*동님,</strong> 2025년 11월 02일(일)에</td></tr>
              <tr><td><strong>주문이 완료되었습니다.</strong></td></tr>
            </tbody></table>
            <table><tbody><tr><td></td><td>
              <table><tbody>
                <tr><td></td><td colspan="2"><p>주문번호 │ 202511020A1B2C</p></td><td></td></tr>
                <tr><td colspan="4"></td></tr>
                <tr><td></td><td colspan="2"><span> 홍*동 / 010-****-0000 <br> [집] 서울특별시 가나구 다라로 </span></td><td></td></tr>
                <tr><td></td>
                  <td><a href="#"><img alt="상품이미지"></a></td>
                  <td>
                    <p> 택배배송 · 주식회사 가나 </p>
                    <p><a href="#"><strong>[가나]</strong> 가나 아기 기저귀 밴드형 4단계 2BOX</a></p>
                    <div>
                      <span> 옵션 : 밴드 4단계 26P(3팩+3팩)</span>
                      <span> 수량 : 1개 </span>
                    </div>
                  </td><td></td></tr>
                <tr><td></td>
                  <td><a href="#"><img alt="상품이미지"></a></td>
                  <td>
                    <p> 쓱배송 · 이마트 </p>
                    <p><a href="#"><strong>[다라]</strong> 키친타월 6롤</a></p>
                    <div>
                      <span> 수량 : 3개 </span>
                    </div>
                  </td><td></td></tr>
              </tbody></table>
            </td></tr></tbody></table>
            <table><tbody><tr><td></td><td>
              <table>
                <thead><tr><th></th><th colspan="2">결제금액</th><th></th></tr></thead>
                <tbody><tr><td></td><td>총 결제금액</td><td><p> 45,600원 </p></td><td></td></tr></tbody>
              </table>
            </td></tr></tbody></table>
            <table><tbody><tr><td></td><td>
              <table>
                <thead><tr><th></th><th colspan="3">적립예정내역</th><th></th></tr></thead>
                <tbody><tr><td></td><td colspan="2"> 신세계포인트 </td><td> 68&nbsp;포인트 </td><td></td></tr></tbody>
              </table>
            </td></tr></tbody></table>
            </div>
        """.trimIndent()
        val items = MailParsers.parse(mail("ssgadmin@ssg.com", "[SSG.COM] 홍*동 고객님께서 주문하신 상품내역입니다.", html))!!
        assertEquals(2, items.size)
        assertEquals("[가나] 가나 아기 기저귀 밴드형 4단계 2BOX, 밴드 4단계 26P(3팩+3팩)", items[0].item)
        assertEquals(1, items[0].qty)
        assertEquals("주식회사 가나", items[0].seller)
        assertEquals("[다라] 키친타월 6롤", items[1].item)
        assertEquals(3, items[1].qty)
        assertEquals("이마트", items[1].seller)
        for (item in items) {
            assertEquals("202511020A1B2C", item.orderId)
            assertEquals(45600L, item.orderTotal)
            val line = OrderJsonl.encode(item)
            assertTrue(!line.contains("홍*동") && !line.contains("가나구") && !line.contains("0000"))
        }
    }

    /** 실제 네이버페이 현장 결제 메일 구조 (2026-12 확인): 표 안의 표, 라벨 칸과 값 칸, 금액 숫자는 span */
    @Test
    fun `네이버페이 현장 결제 실제 구조`() {
        val html = """
            <span><table><tbody><tr><td align="center"><div><table><tbody>
              <tr><td colspan="3" height="60"></td></tr>
              <tr><td width="21"></td><td><table><tbody>
                <tr><td> 네이버페이로<br><span>결제하신 내역</span>입니다. </td></tr>
              </tbody></table></td><td width="21"></td></tr>
              <tr><td rowspan="5" width="21"></td><td><table><tbody>
                <tr><td> 고객명 </td><td> 홍*동님 </td></tr>
                <tr><td> 결제번호 </td><td><a href="https://orders.pay.naver.com/instantPay/detail/20261211NP1111111111">20261211NP1111111111</a></td></tr>
                <tr><td> 결제일자 </td><td>  2026.12.11 19:24 </td></tr>
                <tr><td colspan="2" height="46"></td></tr>
              </tbody></table></td><td rowspan="5" width="21"></td></tr>
              <tr><td><table><tbody>
                <tr><td> 결제정보 </td></tr>
                <tr><td><table><tbody>
                  <tr><td> 가맹점명 </td><td> 가나통닭 </td></tr>
                  <tr><td colspan="2" height="2"></td></tr>
                  <tr><td> 총 결제 금액 </td><td><span>44,000</span>원 </td></tr>
                  <tr><td> ㄴ 상품금액 </td><td><span>44,000</span>원 </td></tr>
                  <tr><td> 결제수단 </td><td> 카드 간편결제 </td></tr>
                </tbody></table></td></tr>
              </tbody></table></td></tr>
              <tr><td><table><tbody>
                <tr><td> 최종결제금액 </td><td><span>44,000</span>원 </td></tr>
              </tbody></table></td></tr>
              <tr><td><table><tbody>
                <tr><td> - 결제 내역은 <a href="#">[페이홈 &gt; 결제내역 &gt; 오프라인]</a>에서 확인 가능합니다. </td></tr>
              </tbody></table></td></tr>
            </tbody></table></div></td></tr></tbody></table></span>
        """.trimIndent()
        val r = MailParsers.parse(mail("naverpayadmin_noreply@navercorp.com", "[네이버페이] 결제하신 내역을 안내해드립니다.", html))!!.single()
        assertEquals("가나통닭", r.merchant)
        assertEquals(44000L, r.amount)
        assertEquals(44000L, r.orderTotal)
        assertEquals("20261211NP1111111111", r.orderId)
        assertEquals("카드 간편결제", r.payMethod)
        assertEquals("2026-12-11T19:24:00+09:00", r.at)
        assertNull(r.item)
        assertTrue(!OrderJsonl.encode(r).contains("홍*동"))
    }

    @Test
    fun `쿠팡 결제수단 줄에서 출금처 - 카드는 앞의 카드 이름, 계좌이체는 뒤의 은행`() {
        assertEquals("가나카드", MailParsers.coupangPayFrom("가나카드쿠페이(카드) / 일시불"))
        assertEquals("가나카드", MailParsers.coupangPayFrom("가나카드 쿠페이(카드) / 3개월"))
        assertEquals("다라은행", MailParsers.coupangPayFrom("쿠페이(계좌이체) / 다라은행"))
        assertNull(MailParsers.coupangPayFrom("쿠페이(카드) / 일시불"))
        assertNull(MailParsers.coupangPayFrom("쿠팡캐시"))
    }

    @Test
    fun `모르는 보낸 사람은 null`() {
        assertNull(MailParsers.parse(mail("news@example.com", "주문하신 내역", "<p>12,000원</p>")))
    }
}
