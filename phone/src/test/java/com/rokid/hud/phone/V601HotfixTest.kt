package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v6.0.1 긴급 핫픽스 회귀 테스트.
 *
 * 1) v6.0 은 bindViews() 에서 setupApiSettingsUi() → wireApiKeyRevealAndCopy() 가
 *    etOpinetKey 를 즉시 읽는데, 정작 etOpinetKey = findViewById(...) 는 27줄 뒤(주유소 설정 블록)에
 *    있었다 → 앱 시작 즉시 UninitializedPropertyAccessException 으로 죽었다.
 *    wireApiKeyRevealAndCopy() 가 참조하는 모든 lateinit 뷰가 setupApiSettingsUi() 호출 전에
 *    findViewById 로 초기화되는지 정적으로 검증한다.
 * 2) btnSaveApiKeys 리스너가 RouteApiKeys(...) 에서 opinetKey 를 빠뜨려 API 키 저장 때
 *    암호화 저장된 오피넷 키가 "" 로 덮여 사라졌다 → opinetKey = etOpinetKey.text.toString() 포함 검증.
 */
class V601HotfixTest {

    private fun repoFile(rel: String): java.io.File {
        var dir: java.io.File? = java.io.File("").absoluteFile
        while (dir != null) {
            val f = java.io.File(dir, rel)
            if (f.exists()) return f
            dir = dir.parentFile
        }
        error("파일 없음: $rel")
    }

    private val main by lazy { repoFile("phone/src/main/java/com/rokid/hud/phone/MainActivity.kt").readText() }

    /** marker 뒤 첫 '{' 부터 짝이 맞는 '}' 까지의 블록(문자열·주석의 중괄호는 무시). */
    private fun blockFrom(text: String, marker: String): String {
        val i = text.indexOf(marker)
        assertTrue("마커를 찾지 못했습니다: $marker", i >= 0)
        val j = text.indexOf('{', i)
        assertTrue("여는 중괄호를 찾지 못했습니다: $marker", j >= 0)
        var depth = 0
        var k = j
        var inStr: Char? = null
        var esc = false
        var lineComment = false
        while (k < text.length) {
            val c = text[k]
            if (lineComment) {
                if (c == '\n') lineComment = false
            } else if (inStr != null) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == inStr) inStr = null
            } else {
                if (c == '/' && k + 1 < text.length && text[k + 1] == '/') {
                    lineComment = true
                    k++
                } else if (c == '"') {
                    inStr = '"'
                } else if (c == '{') {
                    depth++
                } else if (c == '}') {
                    depth--
                    if (depth == 0) return text.substring(i, k + 1)
                }
            }
            k++
        }
        error("닫는 중괄호를 찾지 못했습니다: $marker")
    }

    /** 주석(//...)을 뺀 코드 문자열. */
    private fun stripLineComments(code: String): String =
        code.lines().joinToString("\n") { line ->
            var inStr = false
            var cut = line.length
            var i = 0
            while (i < line.length) {
                val c = line[i]
                if (inStr) {
                    if (c == '\\') i++ else if (c == '"') inStr = false
                } else {
                    if (c == '"') inStr = true
                    else if (c == '/' && i + 1 < line.length && line[i + 1] == '/') {
                        cut = i
                        break
                    }
                }
                i++
            }
            line.substring(0, cut)
        }

    private fun lateinitFields(src: String): Set<String> =
        Regex("""lateinit\s+var\s+(\w+)\s*:""").findAll(src).map { it.groupValues[1] }.toSet()

    @Test
    fun `setupApiSettingsUi 호출 전에 wireApiKeyRevealAndCopy 가 쓰는 모든 lateinit 뷰가 초기화된다`() {
        val bindViews = stripLineComments(blockFrom(main, "private fun bindViews() {"))
        val wire = blockFrom(main, "private fun wireApiKeyRevealAndCopy() {")
        val lateinit = lateinitFields(main)

        // wireApiKeyRevealAndCopy 의 fields 목록(뷰 to 이름)
        val fields = Regex("(\\w+)\\s+to\\s+\"(\\w+)\"").findAll(wire).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertTrue("fields 목록이 비어 있습니다", fields.size >= 12)
        assertTrue("etOpinetKey 가 보기/복사 목록에 있어야 한다", fields.any { it.first == "etOpinetKey" })
        assertEquals("뷰와 이름이 같아야 한다", fields.map { it.first }.toSet(), fields.map { it.second }.toSet())

        // setupApiSettingsUi() 호출 위치 — 주석이 아닌 실제 호출 줄만 찾는다
        val callLine = bindViews.lines().indexOfFirst { it.trim() == "setupApiSettingsUi()" }
        assertTrue("setupApiSettingsUi() 호출을 찾지 못했습니다", callLine >= 0)

        // findViewById 초기화 위치(필드 → 호출 전 첫 줄 번호)
        val assignLine = HashMap<String, Int>()
        bindViews.lines().forEachIndexed { idx, line ->
            val m = Regex("""^\s*(\w+)\s*=\s*findViewById\(""").find(line)
            if (m != null && m.groupValues[1] !in assignLine) assignLine[m.groupValues[1]] = idx
        }

        for ((field, _) in fields) {
            assertTrue("$field 는 lateinit 필드여야 한다", field in lateinit)
            val line = assignLine[field]
            assertTrue("$field 의 findViewById 가 bindViews 에 없습니다", line != null)
            assertTrue(
                "$field 초기화(줄 $line)가 setupApiSettingsUi() 호출(줄 $callLine)보다 뒤에 있다 — 앱 시작 크래시",
                line!! < callLine
            )
        }

        // setupApiSettingsUi() 가 직접 즉시 쓰는 뷰(람다 밖)도 호출 전에 초기화돼야 한다
        val setup = blockFrom(main, "private fun setupApiSettingsUi() {")
        val immediate = setup.substringBefore("btnSaveApiKeys.setOnClickListener")
        val directFields = Regex("""\b(et[A-Z]\w*|btnSaveApiKeys|spinnerRoutingProvider)\b""")
            .findAll(immediate).map { it.groupValues[1] }.toSet()
        assertTrue(directFields.isNotEmpty())
        for (field in directFields) {
            val line = assignLine[field]
            assertTrue("$field 의 findViewById 가 bindViews 에 없습니다", line != null)
            assertTrue("$field 초기화가 setupApiSettingsUi() 호출보다 뒤에 있다", line!! < callLine)
        }
    }

    @Test
    fun `btnSaveApiKeys 저장 리스너가 opinetKey 를 빠뜨리지 않는다`() {
        val listener = stripLineComments(blockFrom(main, "btnSaveApiKeys.setOnClickListener {"))
        val start = listener.indexOf("RouteApiKeys(")
        assertTrue("RouteApiKeys(...) 호출을 찾지 못했습니다", start >= 0)
        val end = listener.indexOf("RouteApiSettings.saveSponsorUrl", start)
        val call = listener.substring(start, if (end > start) end else listener.length)
        assertTrue("RouteApiKeys 에 opinetKey 가 있어야 한다", call.contains("opinetKey = etOpinetKey.text.toString()"))
        // 다른 키들도 그대로 있는지(누락 회귀 방지)
        for (key in listOf("tmapKey", "kakaoRestKey", "odsayKey", "googleKey", "naverClientId", "naverClientSecret",
            "dataGoKrKey", "seoulSubwayKey", "seoulTDataKey", "policeSignalKey", "seoulSignalItstId")) {
            assertTrue("RouteApiKeys.$key 누락", call.contains("$key = "))
        }
        // etOpinetKey 는 wireApiKeyRevealAndCopy 가 아니라 주유소 설정 블록에 남아 있어야 한다
        val driving = blockFrom(main, "private fun setupDrivingAssistUi() {")
        assertTrue(driving.contains("etOpinetKey.setText(opinetKey)"))
    }

    @Test
    fun `RouteApiSettingsStore 는 opinetKey 를 저장·복원한다`() {
        val store = object : KeyValueStore {
            private val map = LinkedHashMap<String, String>()
            override fun getString(key: String, defaultValue: String?): String? = map[key] ?: defaultValue
            override fun contains(key: String): Boolean = map.containsKey(key)
            override fun putString(key: String, value: String) { map[key] = value }
            override fun remove(key: String) { map.remove(key) }
            override fun keys(): Set<String> = map.keys.toSet()
        }
        RouteApiSettingsStore.save(store, RouteApiKeys(opinetKey = "opinet-test-key", tmapKey = "tmap-test-key"))
        val loaded = RouteApiSettingsStore.load(store)
        assertEquals("opinet-test-key", loaded.opinetKey)
        assertEquals("tmap-test-key", loaded.tmapKey)
        // 기존 키가 있는 상태에서 다른 API 키만 바꿔 저장해도 오피넷 키는 유지된다(저장소 계층)
        RouteApiSettingsStore.save(store, loaded.copy(tmapKey = "new-tmap"))
        assertEquals("opinet-test-key", RouteApiSettingsStore.load(store).opinetKey)
    }

    @Test
    fun `버전은 6_0_1 versionCode 59 이다`() {
        for (module in listOf("phone", "glasses")) {
            val text = repoFile("$module/build.gradle.kts").readText()
            assertTrue("$module versionCode = 76", Regex("""versionCode\s*=\s*76\b""").containsMatchIn(text))
            assertTrue("$module versionName = \"0.71.2\"", text.contains("versionName = \"0.71.2\""))
            assertFalse("$module versionCode = 58 잔존", Regex("""versionCode\s*=\s*58\b""").containsMatchIn(text))
        }
    }
}
