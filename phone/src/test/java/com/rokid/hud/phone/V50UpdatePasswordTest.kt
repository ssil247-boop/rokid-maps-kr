package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v5.0 **펌업 다운로드 비밀번호 게이트** 단위 테스트.
 *
 * 보안 원칙: 비밀번호 원문은 코드·리소스·주석·문서에 남기지 않는다. 솔트 + SHA-256 해시로만 검증한다.
 * (이 테스트에서도 원문을 문자열 리터럴로 쓰지 않고 코드포인트로 구성해 정답 입력을 만든다.)
 *
 *  - 맞는 비번 통과 / 틀린 비번·빈 값·공백·자릿수 오류·숫자 아님 차단
 *  - 해시 알고리즘 검증(SHA-256("abc") 표준 벡터, 솔트+비번 해시 == EXPECTED_HASH)
 *  - 평문 비노출(앱 소스·리소스·README/CHANGELOG 검사)
 *  - 다이얼로그 게이트 배선: 매번 공란·numberPassword·힌트 "비밀번호 입력"·autofill/저장 없음,
 *    폰 업데이트 다운로드·안경 수동 펌업 진입 전에 prompt, 자동 펌업은 새 다운로드 차단
 */
class V50UpdatePasswordTest {

    /** 테스트용 정답 입력 — 평문 리터럴 없이 코드포인트로 구성(0x30='0' …). v0.88: 같은 숫자 네 자리로 교체. */
    private val correct: String = listOf(0x30, 0x30, 0x30, 0x30).map { it.toChar() }.joinToString("")

    /** 이전(v0.87) 비밀번호 — v0.88 부터 거부되어야 한다. 코드포인트로만 구성. */
    private val previous: String = listOf(0x30, 0x35, 0x31, 0x33).map { it.toChar() }.joinToString("")

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    // ── 1. 검증 로직 ─────────────────────────────────────────────────────

    @Test
    fun `맞는 4자리 비밀번호는 통과한다`() {
        assertTrue(UpdatePasswordPolicy.verify(correct))
        assertEquals("", UpdatePasswordPolicy.resultMessage(correct))
        // 앞뒤 공백은 다듬고 통과
        assertTrue(UpdatePasswordPolicy.verify(" $correct "))
    }

    @Test
    fun `틀린 비밀번호와 빈 값·공백은 차단한다`() {
        // v0.88: 이전 비밀번호·다른 숫자·형식 오류는 모두 거부
        assertFalse(UpdatePasswordPolicy.verify(previous))
        assertEquals("비밀번호가 맞지 않습니다.", UpdatePasswordPolicy.resultMessage(previous))
        assertFalse(UpdatePasswordPolicy.verify("1234"))
        assertFalse(UpdatePasswordPolicy.verify(""))
        assertFalse(UpdatePasswordPolicy.verify("   "))
        assertFalse(UpdatePasswordPolicy.verify(null))
        assertFalse(UpdatePasswordPolicy.verify("051"))
        assertFalse(UpdatePasswordPolicy.verify("${correct}0"))
        assertFalse(UpdatePasswordPolicy.verify("${correct.dropLast(1)} 3"))
        assertFalse(UpdatePasswordPolicy.verify("abcd"))
        assertEquals("비밀번호가 맞지 않습니다.", UpdatePasswordPolicy.resultMessage(""))
    }

    @Test
    fun `해시는 솔트와 SHA-256 으로만 검증한다`() {
        // SHA-256 표준 테스트 벡터
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", UpdatePasswordPolicy.sha256Hex("abc"))
        assertEquals(64, UpdatePasswordPolicy.EXPECTED_HASH.length)
        assertTrue(UpdatePasswordPolicy.EXPECTED_HASH.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(UpdatePasswordPolicy.EXPECTED_HASH, UpdatePasswordPolicy.hashOf(correct))
        // 4자리 숫자 형식 검사
        assertTrue(UpdatePasswordPolicy.isWellFormed(correct))
        assertFalse(UpdatePasswordPolicy.isWellFormed(""))
        assertFalse(UpdatePasswordPolicy.isWellFormed("$correct "))
        assertFalse(UpdatePasswordPolicy.isWellFormed("051a"))
    }

    // ── 2. 평문 비노출 ───────────────────────────────────────────────────

    @Test
    fun `비밀번호 평문이 앱 소스·리소스·문서에 남아 있지 않다`() {
        val targets = listOf(
            "phone/src/main/java/com/rokid/hud/phone/UpdatePasswordPolicy.kt",
            "phone/src/main/java/com/rokid/hud/phone/UpdatePasswordGate.kt",
            "phone/src/main/java/com/rokid/hud/phone/MainActivity.kt",
            "phone/src/main/java/com/rokid/hud/phone/UpdateManager.kt",
            "phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt",
            "phone/src/main/res/layout/settings_panel_update.xml",
            "phone/src/main/res/values/strings.xml",
            "README.md",
            "CHANGELOG.md",
            // v6.0 R7-02: 테스트 파일 자체에도 실비번 리터럴이 남지 않았는지 함께 검사한다
            "phone/src/test/java/com/rokid/hud/phone/V52UiWiringTest.kt",
            "phone/src/test/java/com/rokid/hud/phone/V50UpdatePasswordTest.kt"
        )
        for (path in targets) {
            val f = repoFile(path)
            val text = f.readText()
            assertFalse("평문 비밀번호 노출: $path", text.contains("\"$correct\"") || text.contains(" $correct "))
        }
    }

    // ── 3. 다이얼로그 게이트 ─────────────────────────────────────────────

    @Test
    fun `다이얼로그는 매번 공란·숫자 마스킹·힌트 비밀번호 입력·자동 채우기 없음이다`() {
        val gate = repoFile("phone/src/main/java/com/rokid/hud/phone/UpdatePasswordGate.kt").readText()
        assertTrue(gate.contains("InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD"))
        assertTrue(gate.contains("InputFilter.LengthFilter(UpdatePasswordPolicy.LENGTH)"))
        assertTrue(gate.contains("hint = UpdatePasswordPolicy.HINT"))
        assertTrue(gate.contains("setText(\"\")"))
        assertTrue(gate.contains("isSaveEnabled = false"))
        assertTrue(gate.contains("importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO"))
        assertFalse("setAutofillHints 로 채우지 않는다", gate.contains("setAutofillHints("))
        assertTrue(gate.contains("input.error = UpdatePasswordPolicy.WRONG_MESSAGE"))
        assertTrue(gate.contains("Toast.makeText(activity, UpdatePasswordPolicy.WRONG_MESSAGE"))
        assertTrue(UpdatePasswordPolicy.HINT == "비밀번호 입력")
        assertFalse("힌트에 숫자 없음", UpdatePasswordPolicy.HINT.any { it.isDigit() })
        // 저장된 비번을 불러오는 코드가 없다
        assertFalse(gate.contains("getString(UpdatePasswordPolicy"))
        assertFalse(gate.contains("getSharedPreferences"))
    }

    @Test
    fun `폰 업데이트 다운로드와 안경 수동 펌업은 비밀번호 게이트를 거친다`() {
        val main = repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText()
        // runUpdateCheck: 새 버전이면 prompt → downloadAndInstallPhoneUpdate
        assertTrue(main.contains("UpdatePasswordGate.prompt(this) { downloadAndInstallPhoneUpdate() }"))
        // btnGlassesFirmware: prompt → pushGlassesUpdate(manual = true)
        assertTrue(main.contains("UpdatePasswordGate.prompt(this) {"))
        assertTrue(main.contains("svc.pushGlassesUpdate(manual = true)"))
        assertEquals(2, Regex("UpdatePasswordGate\\.prompt\\(").findAll(main).count())
        // 게이트 없이 바로 downloadAndInstallPhoneUpdate 를 부르는 곳은 없다
        val directCalls = Regex("downloadAndInstallPhoneUpdate\\(\\)").findAll(main).count()
        assertTrue("다운로드 호출은 게이트 콜백 포함 2곳", directCalls == 2)
    }

    @Test
    fun `자동 안경 펌업은 새 다운로드를 하지 않고 이미 받아 둔 APK 만 전송한다`() {
        val mgr = repoFile("phone/src/main/java/com/rokid/hud/phone/UpdateManager.kt").readText()
        assertTrue(mgr.contains("allowNetworkDownload: Boolean = true"))
        assertTrue(mgr.contains("if (!allowNetworkDownload && cachedApk(assetName, versionCode) == null)"))
        assertTrue(mgr.contains("PASSWORD_REQUIRED_MESSAGE"))
        val svc = repoFile("phone/src/main/java/com/rokid/hud/phone/HudStreamingService.kt").readText()
        assertTrue(svc.contains("allowNetworkDownload = manual"))
        // 수동 펌업(manual=true)만 새로 내려받는다
        assertTrue(svc.contains("fun pushGlassesUpdate(manual: Boolean = true)"))
    }
}
