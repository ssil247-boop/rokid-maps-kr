package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v3.3 **백업 차단 · 평문 HTTP 최소화 · 불필요 권한 제거** 설정 검증 테스트.
 *
 * 실제 저장소의 AndroidManifest.xml 과 res/xml 의 XML 을 읽어
 * 의도한 보안 설정이 빠지거나 되돌아가지 않았는지 확인한다.
 */
class SecurityConfigV33Test {

    // ── 파일·XML 도우미 ─────────────────────────────────────────────────

    private fun repoFile(relative: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        throw AssertionError("파일을 찾지 못했습니다: $relative (cwd=${File("").absolutePath})")
    }

    private fun parseXml(relative: String): Element {
        val text = repoFile(relative).readText()
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(InputSource(StringReader(text)))
        return doc.documentElement
    }

    private fun children(parent: Element, tag: String): List<Element> {
        val list = parent.getElementsByTagName(tag)
        return (0 until list.length).map { list.item(it) as Element }
    }

    private fun appElement(manifest: Element): Element =
        children(manifest, "application").first()

    private fun permissions(manifest: Element): List<String> =
        children(manifest, "uses-permission").map { it.getAttribute("android:name") }

    // ── 1. 매니페스트: 백업 차단 · 평문 금지 · 권한 ───────────────────────

    @Test
    fun `폰 매니페스트 - allowBackup false, 백업 규칙·네트워크 보안 설정 연결, usesCleartextTraffic 없음`() {
        val manifest = parseXml("phone/src/main/AndroidManifest.xml")
        val app = appElement(manifest)
        assertEquals("false", app.getAttribute("android:allowBackup"))
        assertEquals("@xml/backup_rules", app.getAttribute("android:fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))
        assertEquals("@xml/network_security_config", app.getAttribute("android:networkSecurityConfig"))
        assertTrue(
            "usesCleartextTraffic=\"true\" 가 없어야 한다",
            app.getAttribute("android:usesCleartextTraffic") != "true"
        )
    }

    @Test
    fun `안경 매니페스트 - allowBackup false, usesCleartextTraffic 제거, WRITE_SECURE_SETTINGS 제거`() {
        val manifest = parseXml("glasses/src/main/AndroidManifest.xml")
        val app = appElement(manifest)
        assertEquals("false", app.getAttribute("android:allowBackup"))
        assertEquals("@xml/backup_rules", app.getAttribute("android:fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))
        assertEquals("@xml/network_security_config", app.getAttribute("android:networkSecurityConfig"))
        assertTrue(
            "usesCleartextTraffic=\"true\" 가 없어야 한다",
            app.getAttribute("android:usesCleartextTraffic") != "true"
        )

        val perms = permissions(manifest)
        assertFalse(
            "WRITE_SECURE_SETTINGS 는 일반 앱에 부여되지 않으므로 제거",
            perms.any { it.endsWith("WRITE_SECURE_SETTINGS") }
        )
        // 기존 기능에 쓰는 권한은 유지 (회귀 방지)
        assertTrue(perms.contains("android.permission.INTERNET"))
        assertTrue(perms.contains("android.permission.BLUETOOTH_CONNECT"))
        assertTrue(perms.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertTrue(perms.contains("android.permission.WRITE_SETTINGS"))
        assertTrue(perms.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
    }

    // ── 2. network_security_config: 기본 평문 금지 + 한 도메인만 허용 ────

    @Test
    fun `폰 network_security_config - 기본 평문 금지, swopenapi 와 UTIC 두 도메인만 허용`() {
        val root = parseXml("phone/src/main/res/xml/network_security_config.xml")
        val base = children(root, "base-config")
        assertEquals(1, base.size)
        assertEquals("false", base[0].getAttribute("cleartextTrafficPermitted"))
        assertEquals(1, children(base[0], "trust-anchors").size)

        val domains = children(root, "domain-config")
        assertEquals("평문 허용 도메인 설정은 1개만", 1, domains.size)
        assertEquals("true", domains[0].getAttribute("cleartextTrafficPermitted"))
        val domainEls = children(domains[0], "domain")
        // v5.2 (#17): 경찰청 UTIC 신호 개방 데이터(HTTP 만 제공) 도메인이 추가됐다
        assertEquals(2, domainEls.size)
        val allowed = domainEls.map { it.textContent.trim().lowercase() }.toSet()
        assertEquals(setOf("swopenapi.seoul.go.kr", "tsihub.utic.go.kr"), allowed)
        domainEls.forEach { assertEquals("false", it.getAttribute("includeSubdomains")) }
        assertEquals("true", domains[0].getAttribute("cleartextTrafficPermitted"))
    }

    @Test
    fun `안경 network_security_config - 기본 평문 금지, 평문 허용 도메인 없음`() {
        val root = parseXml("glasses/src/main/res/xml/network_security_config.xml")
        val base = children(root, "base-config")
        assertEquals(1, base.size)
        assertEquals("false", base[0].getAttribute("cleartextTrafficPermitted"))
        assertTrue("평문 허용 도메인 설정 없음", children(root, "domain-config").isEmpty())
    }

    @Test
    fun `소스의 http URL 도메인은 서울 열린데이터광장과 UTIC 뿐이고 그것만 허용 목록에 있다`() {
        val hostPattern = Regex("""http://([A-Za-z0-9][A-Za-z0-9.\-]*)""")
        val hosts = mutableSetOf<String>()
        for (module in listOf("phone", "glasses")) {
            val srcDir = repoFile("$module/src/main/java")
            srcDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                hostPattern.findAll(file.readText()).forEach { match ->
                    val host = match.groupValues[1].trimEnd('.').lowercase()
                    // 코드의 URL 리터럴만: 도메인처럼 하이픈·점이 있는 호스트
                    if (host.contains('.')) hosts.add(host)
                }
            }
        }
        // v5.2 (#17): UTIC(인천 TOD 신호 계획표)는 공식 명세서상 HTTP 만 제공해 허용 목록에 함께 있다
        assertEquals(setOf("swopenapi.seoul.go.kr", "tsihub.utic.go.kr"), hosts)

        // network_security_config 허용 도메인과 소스의 평문 호출 도메인이 일치한다
        val root = parseXml("phone/src/main/res/xml/network_security_config.xml")
        val allow = children(root, "domain-config")
            .filter { it.getAttribute("cleartextTrafficPermitted") == "true" }
            .flatMap { children(it, "domain") }
            .map { it.textContent.trim().lowercase() }
            .toSet()
        assertEquals(hosts, allow)
    }

    // ── 3. 백업 규칙: 민감 프리퍼런스 제외 ───────────────────────────────

    private fun assertFullBackupExcludesSharedPrefs(relative: String) {
        val root = parseXml(relative)
        assertEquals("full-backup-content", root.tagName)
        val excludes = children(root, "exclude")
        assertTrue(
            "$relative: sharedpref 도메인 제외",
            excludes.any {
                it.getAttribute("domain") == "sharedpref" &&
                    (it.getAttribute("path") == "." || it.getAttribute("path") == "")
            }
        )
    }

    private fun assertDataExtractionExcludesSharedPrefs(relative: String) {
        val root = parseXml(relative)
        assertEquals("data-extraction-rules", root.tagName)
        for (section in listOf("cloud-backup", "device-transfer")) {
            val block = children(root, section)
            assertEquals("$relative: $section 한 개", 1, block.size)
            val excludes = children(block[0], "exclude")
            assertTrue(
                "$relative: $section sharedpref 도메인 제외",
                excludes.any {
                    it.getAttribute("domain") == "sharedpref" &&
                        (it.getAttribute("path") == "." || it.getAttribute("path") == "")
                }
            )
        }
    }

    @Test
    fun `폰·안경 백업 규칙 파일이 모든 공유 프리퍼런스(키·좌표·최근 검색 포함)를 제외한다`() {
        for (module in listOf("phone", "glasses")) {
            assertFullBackupExcludesSharedPrefs("$module/src/main/res/xml/backup_rules.xml")
            assertDataExtractionExcludesSharedPrefs("$module/src/main/res/xml/data_extraction_rules.xml")
        }
    }

    @Test
    fun `민감 프리퍼런스 파일 이름이 백업 제외 대상과 일치한다`() {
        val backup = repoFile("phone/src/main/res/xml/backup_rules.xml").readText()
        val extract = repoFile("phone/src/main/res/xml/data_extraction_rules.xml").readText()
        // sharedpref 도메인 전체(".")를 제외하므로 API 키·암호화 저장소·우리집/회사·최근 검색이 모두 포함된다.
        assertTrue(backup.contains("domain=\"sharedpref\""))
        assertTrue(extract.contains("domain=\"sharedpref\""))
        assertEquals("rokid_route_api_prefs_secure", SecurePrefsSpec.SECURE_PREFS_NAME)
        assertEquals("rokid_route_api_prefs", SecurePrefsSpec.LEGACY_PREFS_NAME)
        assertEquals("rokid_hud_prefs", RecentSearchesManager.PREFS)
        assertNotNull(repoFile("phone/src/main/java/com/rokid/hud/phone/HomeWorkPlaces.kt"))
    }

    // ── 4. 버전 ──────────────────────────────────────────────────────────

    @Test
    fun `폰·안경 버전이 6_0_1 versionCode 59`() {
        for (module in listOf("phone", "glasses")) {
            val text = repoFile("$module/build.gradle.kts").readText()
            assertTrue("$module versionCode = 76", Regex("""versionCode\s*=\s*76\b""").containsMatchIn(text))
            assertTrue("$module versionName = \"0.71.2\"", text.contains("versionName = \"0.71.2\""))
        }
    }
}
