package com.rokid.hud.phone

import java.util.Locale

/**
 * v3.3: 안경 알림 미러링 개인정보 필터.
 *
 * 금융·인증(은행·카드·간편결제·증권·보험·OTP·인증번호·본인확인 등) 알림은
 * 기본적으로 안경 HUD 로 보내지 않는다.
 *
 * 순수 함수라서 JVM 단위 테스트([NotificationMirrorFilterTest])로 정책을 검증한다.
 */
object NotificationMirrorFilter {

    /**
     * 금융·결제·인증 앱 패키지 이름 조각(소문자).
     * 가능한 한 넓게 차단하는 쪽이 안전하므로, 은행·카드·페이·증권·인증 앱의 흔한 토큰을 포함한다.
     */
    private val SENSITIVE_PACKAGE_TOKENS = listOf(
        // 은행
        "bank", "banking", "banc", "kbstar", "shinhan", "woori", "hanabank", "hana",
        "nonghyup", "nhb", "ibk", "kakaobank", "kbank", "tossbank", "scjeil", "scfirst",
        // 카드
        "card", "kbcard", "hyundaicard", "lottecard", "bccard", "samsungcard",
        // 간편결제
        "pay", "kakaopay", "naverpay", "payco", "spay", "samsungpay", "tosspay",
        "toss", "kakaopay",
        // 증권·보험·자산
        "securities", "invest", "miraeasset", "kyobo", "insur",
        // 인증·OTP
        "otp", "authenticator", "auth", "cert", "pass", "ahnlab", "kcb", "siren",
        "ksign", "dreamsecurity", "samsungpass"
    )

    /**
     * 금융·인증 알림 내용 키워드(공백 제거·소문자 비교).
     * `인증 번호`처럼 띄어 쓴 경우도 잡도록 공백을 모두 제거한 문자열에서 찾는다.
     */
    private val SENSITIVE_CONTENT_KEYWORDS = listOf(
        // 인증·OTP
        "인증번호", "인증코드", "보안코드", "승인번호", "승인코드", "일회용",
        "본인확인", "본인인증", "비밀번호", "간편비밀번호", "인증서", "인증",
        "otp", "verificationcode", "verification", "securitycode", "onetimepass",
        "onetimecode", "password", "passcode", "authenticationcode", "2fa", "two-factor",
        // 금융 거래
        "은행", "카드", "체크카드", "신용카드", "입금", "출금", "이체", "잔액", "결제",
        "승인", "송금", "계좌", "대출", "예금", "적금", "펀드", "주식", "증권", "투자",
        "보험", "연금", "금융", "카카오뱅크", "카카오페이", "네이버페이", "페이코",
        "삼성페이", "토스", "국민은행", "신한은행", "우리은행", "하나은행", "농협",
        "기업은행", "한국은행",
        "bank", "card", "account", "transfer", "payment", "withdraw", "deposit", "balance"
    )

    private val WHITESPACE = Regex("\\s+")

    /** 금융·결제·인증 앱의 알림인지 (패키지 이름 기준). */
    fun isSensitivePackage(packageName: String?): Boolean {
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (pkg.isEmpty()) return false
        return SENSITIVE_PACKAGE_TOKENS.any { pkg.contains(it) }
    }

    /** 제목·본문에 금융·인증 정보가 있는지 (내용 기준). */
    fun containsSensitiveContent(title: String?, text: String?): Boolean {
        val compact = ((title ?: "") + " " + (text ?: ""))
            .lowercase(Locale.ROOT)
            .replace(WHITESPACE, "")
        if (compact.isEmpty()) return false
        return SENSITIVE_CONTENT_KEYWORDS.any { compact.contains(it) }
    }

    /**
     * 이 알림을 안경으로 미러링해도 되는지.
     * 금융·인증 앱이거나 금융·인증 내용이면 false, 일반 알림이면 true.
     */
    fun shouldMirror(packageName: String?, title: String?, text: String?): Boolean {
        if (title.isNullOrBlank() && text.isNullOrBlank()) return false
        if (isSensitivePackage(packageName)) return false
        if (containsSensitiveContent(title, text)) return false
        return true
    }
}
