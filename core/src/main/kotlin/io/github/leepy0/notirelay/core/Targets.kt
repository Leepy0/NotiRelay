package io.github.leepy0.notirelay.core

/** 수집 대상 종류 */
enum class TargetKind {
    /** 금융·쇼핑 앱: 패키지 이름으로 구분 */
    APP,
    /** 카카오톡 알림톡 발신자: 알림 제목으로 구분 */
    KAKAO_SENDER,
    /** 문자 앱: [Web발신] 문자만 수집 */
    SMS_APP,
}

/** 수집 대상 한 곳 */
data class Target(
    val kind: TargetKind,
    /** APP·SMS_APP은 패키지 이름, KAKAO_SENDER는 발신자 이름 */
    val key: String,
    /** 화면에 보일 이름 */
    val label: String,
    val enabled: Boolean = true,
    /** 기록의 src 값. 비어 있으면 key를 쓴다 */
    val src: String = "",
) {
    val id: String get() = "${kind.name}:$key"
    val srcValue: String get() = src.ifEmpty { key }
}

/** 처음 설치했을 때의 수집 대상 목록 (한국 생활 기준, 2026-12-11 Play 스토어에서 패키지 이름 확인) */
object DefaultTargets {
    const val KAKAO = "com.kakao.talk"
    const val SRC_SAMSUNGCARD = "samsungcard"

    private fun app(pkg: String, label: String) = Target(TargetKind.APP, pkg, label)
    private fun kakao(sender: String, src: String = "") = Target(TargetKind.KAKAO_SENDER, sender, sender, src = src)
    private fun sms(pkg: String, label: String) = Target(TargetKind.SMS_APP, pkg, label)

    val all: List<Target> = listOf(
        // 카카오톡 알림톡 발신자. 삼성카드 외 이름은 추정이라 실제 알림을 보고 고친다
        kakao("삼성카드", SRC_SAMSUNGCARD),
        kakao("MG새마을금고"), kakao("토스"), kakao("토스뱅크"), kakao("네이버페이"), kakao("카카오페이"), kakao("카카오뱅크"),
        kakao("신한카드"), kakao("KB국민카드"), kakao("현대카드"), kakao("롯데카드"), kakao("하나카드"),
        kakao("우리카드"), kakao("NH농협카드"), kakao("BC카드"),
        // 카드·간편결제
        app("kr.co.samsungcard.mpocket", "삼성카드"),
        app("net.ib.android.smcard", "모니모"),
        app("com.samsung.android.spay", "삼성월렛"),
        app("viva.republica.toss", "토스"),
        app("com.naverfin.payapp", "네이버페이"),
        app("com.nhn.android.search", "네이버"),
        app("com.kakaopay.app", "카카오페이"),
        app("com.nhnent.payapp", "PAYCO"),
        app("com.shcard.smartpay", "신한 SOL페이"),
        app("com.kbcard.cxh.appcard", "KB Pay"),
        app("com.hyundaicard.appcard", "현대카드"),
        app("com.lcacApp", "디지로카"),
        app("com.hanaskcard.paycla", "하나Pay"),
        app("com.wooricard.smartapp", "우리WON카드"),
        app("nh.smart.nhallonepay", "NH pay"),
        app("kvp.jjy.MispAndroid320", "페이북"),
        // 은행
        app("com.smg.spbs", "MG더뱅킹"),
        app("com.smg.mgnoti", "MG스마트알림"),
        app("com.kbstar.kbbank", "KB스타뱅킹"),
        app("com.shinhan.sbanking", "신한 슈퍼SOL"),
        app("com.wooribank.smart.npib", "우리WON뱅킹"),
        app("com.hanabank.oqf", "하나원큐"),
        app("nh.smart.banking", "NH스마트뱅킹"),
        app("com.nonghyup.nhallonebank", "NH올원뱅크"),
        app("nh.smart.nhcok", "NH콕뱅크"),
        app("com.ibk.android.ionebank", "i-ONE Bank"),
        app("com.IBK.SmartPush.app", "i-ONE 알림"),
        app("com.kakaobank.channel", "카카오뱅크"),
        app("com.kbankwith.smartbank", "케이뱅크"),
        app("com.epost.psf.sdsi", "우체국뱅킹"),
        // 쇼핑·배달
        app("com.coupang.mobile", "쿠팡"),
        app("com.coupang.mobile.eats", "쿠팡이츠"),
        app("com.sampleapp", "배달의민족"),
        app("kr.co.ssg", "SSG.COM"),
        // 문자 앱 (패키지 이름은 스토어에서 확인하지 못함)
        sms("com.samsung.android.messaging", "삼성 메시지"),
        sms("com.google.android.apps.messaging", "Google 메시지"),
    )
}
