package com.rokid.hud.phone

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.3 **금융·인증 알림 미러링 기본 차단 필터** 단위 테스트.
 *
 * 은행·카드·간편결제·증권·OTP/인증 앱의 알림과, 일반 메신저로 와도
 * 인증번호·승인번호·이체·잔액 같은 금융·인증 내용이 담긴 알림은 안경으로 보내지 않는다.
 */
class NotificationMirrorFilterTest {

    // ── 1. 민감 앱 패키지 차단 ───────────────────────────────────────────

    @Test
    fun `은행 카드 결제 인증 앱의 알림은 내용과 무관하게 차단한다`() {
        val sensitivePackages = listOf(
            "com.kbstar.kbbank",
            "com.kbstar.kbcard",
            "com.kbcard.cxh.appcard",
            "com.shinhan.smartcaremgr",
            "com.shinhan.sol",
            "com.wooribank.smart.npib",
            "com.hana.hanamobile",
            "com.nonghyup.mobile",
            "com.ibk.ibkbank",
            "com.kakaobank.channel",
            "com.kakaopay.app",
            "com.viva.republica.toss",
            "com.nhn.android.naverpay",
            "com.nhn.android.payco",
            "com.samsung.android.spay",
            "com.google.android.apps.authenticator2",
            "com.ahnlab.v3mobileplus",
            "com.pass.android",
            "com.paypal.android.p2pmobile"
        )
        for (pkg in sensitivePackages) {
            assertTrue("민감 앱으로 인식: $pkg", NotificationMirrorFilter.isSensitivePackage(pkg))
            assertFalse(
                "금융·인증 앱 알림은 차단: $pkg",
                NotificationMirrorFilter.shouldMirror(pkg, "안내", "방금 도착한 소식이 있습니다")
            )
        }
    }

    @Test
    fun `일반 메신저 지도 배달 음악 앱은 패키지 이름으로 차단하지 않는다`() {
        val normalPackages = listOf(
            "com.kakao.talk",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.deskclock",
            "com.google.android.gm",
            "com.nhn.android.nmap",
            "com.airbnb.android",
            "com.baemin.order"
        )
        for (pkg in normalPackages) {
            assertFalse("일반 앱: $pkg", NotificationMirrorFilter.isSensitivePackage(pkg))
            assertTrue(
                "일반 알림은 허용: $pkg",
                NotificationMirrorFilter.shouldMirror(pkg, "엄마", "저녁 먹었어?")
            )
        }
    }

    // ── 2. 내용 기반 차단 (일반 앱으로 와도) ─────────────────────────────

    @Test
    fun `인증번호 OTP 본인확인 내용은 일반 앱 알림이어도 차단한다`() {
        val blocked = listOf(
            "문자" to "[Web발신] 인증번호 123456 입력하세요",
            "안내" to "인증 번호: 482913",
            "카카오" to "OTP 123456 (3분 이내 입력)",
            "Google" to "Your verification code is 123456",
            "본인확인" to "본인확인을 완료해 주세요",
            "보안" to "일회용 보안코드: 908172"
        )
        for ((title, text) in blocked) {
            assertTrue("내용 인식: $text", NotificationMirrorFilter.containsSensitiveContent(title, text))
            assertFalse(
                "인증 내용은 차단: $text",
                NotificationMirrorFilter.shouldMirror("com.kakao.talk", title, text)
            )
        }
    }

    @Test
    fun `은행 카드 입출금 이체 잔액 내용은 일반 앱 알림이어도 차단한다`() {
        val blocked = listOf(
            "신한카드" to "승인 12,000원 · 스타벅스",
            "국민은행" to "입금 100,000원",
            "안내" to "이체가 완료되었습니다",
            "계좌" to "잔액 3,250,000원",
            "카드" to "체크카드 결제 승인",
            "토스" to "송금이 완료되었습니다",
            "비밀번호" to "간편비밀번호를 재설정하세요"
        )
        for ((title, text) in blocked) {
            assertFalse(
                "금융 내용은 차단: $title / $text",
                NotificationMirrorFilter.shouldMirror("com.google.android.apps.messaging", title, text)
            )
        }
    }

    @Test
    fun `일반 알림은 그대로 미러링한다`() {
        val allowed = listOf(
            Triple("com.kakao.talk", "엄마", "저녁 먹었어?"),
            Triple("com.baemin.order", "배달", "주문하신 택배가 도착했습니다"),
            Triple("com.google.android.gm", "일정", "내일 오전 10시 회의"),
            Triple("com.android.deskclock", "알람", "오전 7:00 알람"),
            Triple("com.nhn.android.nmap", "내비", "출발 시간이 20분 늦어졌습니다"),
            Triple("com.kakao.talk", "친구", "카페 쿠폰 받아가세요"),
            Triple("com.google.android.apps.messaging", "문자", "내일 시간 괜찮아?")
        )
        for ((pkg, title, text) in allowed) {
            assertTrue(
                "일반 알림 허용: $title / $text",
                NotificationMirrorFilter.shouldMirror(pkg, title, text)
            )
        }
    }

    @Test
    fun `제목과 본문이 모두 비었으면 미러링하지 않는다`() {
        assertFalse(NotificationMirrorFilter.shouldMirror("com.kakao.talk", null, null))
        assertFalse(NotificationMirrorFilter.shouldMirror("com.kakao.talk", "  ", ""))
    }

    @Test
    fun `패키지가 없어도 민감 내용이면 차단하고 일반 내용이면 허용한다`() {
        assertFalse(NotificationMirrorFilter.shouldMirror(null, "은행", "이체 완료"))
        assertTrue(NotificationMirrorFilter.shouldMirror(null, "알림", "새 메시지가 도착했습니다"))
    }

    @Test
    fun `영문 금융 키워드도 차단한다`() {
        assertFalse(NotificationMirrorFilter.shouldMirror("com.example.app", "Bank", "Your account balance is $120"))
        assertFalse(NotificationMirrorFilter.shouldMirror("com.example.app", "Card", "Payment of $12 approved"))
        assertFalse(NotificationMirrorFilter.shouldMirror("com.example.app", "Security", "Your one-time passcode"))
        assertFalse(NotificationMirrorFilter.shouldMirror("com.example.app", "Auth", "2FA code: 123456"))
    }
}
