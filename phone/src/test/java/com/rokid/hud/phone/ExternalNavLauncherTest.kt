package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.5 단위 테스트 — **순정 내비 공식 딥링크 빌더**([ExternalNavLauncher]) ·
 * **기본 연동 순정 앱 설정**([PreferredMirrorAppSetting]) · 원스톱/오디오 양보 정책([MirrorNavPolicy]).
 *
 *  - 네이버지도 공식 스펙: `nmap://route/{car|public|walk|bicycle}?dlat=&dlng=&dname=&appname=`
 *  - 티맵: `tmap://route?goalname=&goalx={경도}&goaly={위도}`
 *  - 카카오내비: `kakaonavi://navigate?...` → 실패 시 공식 `kakaomap://route?ep=&by=` 폴백
 *  - URL 인코딩(한글·공백·특수문자) · 좌표 소수점 · 빈 이름 폴백 · appname 필수
 */
class ExternalNavLauncherTest {

    private val lat = 37.4563
    private val lng = 126.7052
    private val name = "인천광역시청"

    // ── 1. 네이버지도 — 이동수단 4종 ────────────────────────────────────────

    @Test
    fun `네이버지도 차량·대중교통·도보·자전거 공식 경로 딥링크를 만든다`() {
        val car = ExternalNavLauncher.naverRouteUrl(TravelMode.DRIVING, lat, lng, name)
        assertTrue(car.startsWith("nmap://route/car?"))
        assertTrue(car.contains("dlat=37.4563000"))
        assertTrue(car.contains("dlng=126.7052000"))
        assertTrue(car.contains("dname=%EC%9D%B8%EC%B2%9C%EA%B4%91%EC%97%AD%EC%8B%9C%EC%B2%AD"))
        assertTrue(car.contains("appname=com.rokid.hud.phone"))

        assertTrue(ExternalNavLauncher.naverRouteUrl(TravelMode.TRANSIT, lat, lng, name).startsWith("nmap://route/public?"))
        assertTrue(ExternalNavLauncher.naverRouteUrl(TravelMode.WALKING, lat, lng, name).startsWith("nmap://route/walk?"))
        assertTrue(ExternalNavLauncher.naverRouteUrl(TravelMode.BICYCLE, lat, lng, name).startsWith("nmap://route/bicycle?"))
    }

    @Test
    fun `네이버지도 내비게이션 딥링크와 앱 메인 열기 딥링크에도 appname 이 들어간다`() {
        val navi = ExternalNavLauncher.naverNavigationUrl(lat, lng, "서울역")
        assertTrue(navi.startsWith("nmap://navigation?"))
        assertTrue(navi.contains("dlat=37.4563000"))
        assertTrue(navi.contains("dlng=126.7052000"))
        assertTrue(navi.contains("dname=%EC%84%9C%EC%9A%B8%EC%97%AD"))
        assertTrue(navi.contains("appname=com.rokid.hud.phone"))
        // 네이버는 모든 URL 에 appname 이 필수(공식 문서)
        val main = ExternalNavLauncher.mainUrl(PreferredMirrorApp.NAVER, "com.example.app")
        assertEquals("nmap://map?appname=com.example.app", main)
    }

    // ── 2. 티맵 — x=경도, y=위도 순서 ────────────────────────────────────────

    @Test
    fun `티맵은 goalx 에 경도 goaly 에 위도를 넣고 이름을 인코딩한다`() {
        val url = ExternalNavLauncher.tmapRouteUrl(lat, lng, name)
        assertTrue(url.startsWith("tmap://route?"))
        assertTrue(url.contains("goalname=%EC%9D%B8%EC%B2%9C%EA%B4%91%EC%97%AD%EC%8B%9C%EC%B2%AD"))
        assertTrue("goalx 는 경도", url.contains("goalx=126.7052000"))
        assertTrue("goaly 는 위도", url.contains("goaly=37.4563000"))
        // 좌표 순서가 바뀌지 않는다 (x < 180, y < 90)
        assertFalse(url.contains("goalx=37.4563000"))
        assertFalse(url.contains("goaly=126.7052000"))
    }

    // ── 3. 카카오내비 + 카카오맵 폴백 ──────────────────────────────────────────

    @Test
    fun `카카오내비는 kakaonavi 스킴 다음에 공식 카카오맵 스킴으로 폴백한다`() {
        val urls = ExternalNavLauncher.routeUrls(PreferredMirrorApp.KAKAO, lat, lng, name, TravelMode.DRIVING)
        assertEquals(2, urls.size)
        assertTrue(urls[0].startsWith("kakaonavi://navigate?"))
        assertTrue(urls[0].contains("name=%EC%9D%B8%EC%B2%9C%EA%B4%91%EC%97%AD%EC%8B%9C%EC%B2%AD"))
        assertTrue("x=경도", urls[0].contains("x=126.7052000"))
        assertTrue("y=위도", urls[0].contains("y=37.4563000"))
        assertEquals("kakaomap://route?ep=37.4563000,126.7052000&by=car", urls[1])
    }

    @Test
    fun `카카오맵 폴백은 이동수단 4종을 car publictransit foot bicycle 로 바꾼다`() {
        assertEquals("kakaomap://route?ep=37.4563000,126.7052000&by=car",
            ExternalNavLauncher.kakaoMapRouteUrl(lat, lng, TravelMode.DRIVING))
        assertEquals("kakaomap://route?ep=37.4563000,126.7052000&by=publictransit",
            ExternalNavLauncher.kakaoMapRouteUrl(lat, lng, TravelMode.TRANSIT))
        assertEquals("kakaomap://route?ep=37.4563000,126.7052000&by=foot",
            ExternalNavLauncher.kakaoMapRouteUrl(lat, lng, TravelMode.WALKING))
        assertEquals("kakaomap://route?ep=37.4563000,126.7052000&by=bicycle",
            ExternalNavLauncher.kakaoMapRouteUrl(lat, lng, TravelMode.BICYCLE))
        // 카카오맵 앱 메인 열기(공식) + 카카오내비 메인
        assertEquals(listOf("kakaonavi://", "kakaomap://open"), ExternalNavLauncher.mainUrls(PreferredMirrorApp.KAKAO))
    }

    // ── 4. 공통 routeUrls · 1순위 routeUrl ────────────────────────────────────

    @Test
    fun `routeUrls 는 앱마다 1순위와 폴백 후보를 순서대로 돌려준다`() {
        val naver = ExternalNavLauncher.routeUrls(PreferredMirrorApp.NAVER, lat, lng, name, TravelMode.WALKING)
        assertEquals(1, naver.size)
        assertTrue(naver[0].startsWith("nmap://route/walk?"))
        assertEquals(naver[0],
            ExternalNavLauncher.routeUrl(PreferredMirrorApp.NAVER, lat, lng, name, TravelMode.WALKING))

        val tmap = ExternalNavLauncher.routeUrls(PreferredMirrorApp.TMAP, lat, lng, name, TravelMode.DRIVING)
        assertEquals(1, tmap.size)
        assertTrue(tmap[0].startsWith("tmap://route?"))

        // appName 을 바꾸면 네이버 appname 도 바뀐다
        val custom = ExternalNavLauncher.routeUrl(PreferredMirrorApp.NAVER, lat, lng, name, TravelMode.DRIVING, "com.other.app")
        assertTrue(custom.contains("appname=com.other.app"))
        assertFalse(custom.contains("com.rokid.hud.phone"))
    }

    // ── 5. URL 인코딩 — 한글·공백·특수문자 ────────────────────────────────────

    @Test
    fun `이름의 한글 공백과 특수문자를 RFC3986 으로 인코딩하고 URL 이 깨지지 않는다`() {
        val tricky = "만수사거리 & (우회전) + 100% #1 = 가나/다"
        val url = ExternalNavLauncher.naverRouteUrl(TravelMode.DRIVING, lat, lng, tricky)
        // 구분자로 쓰는 & 와 = 는 파라미터 구분자 5개(dlat·dlng·dname·appname) 외에 나오면 안 된다
        val query = url.substringAfter("?")
        val pairs = query.split("&")
        assertEquals(4, pairs.size)
        assertEquals("dlat", pairs[0].substringBefore("="))
        assertEquals("dlng", pairs[1].substringBefore("="))
        assertEquals("dname", pairs[2].substringBefore("="))
        assertEquals("appname", pairs[3].substringBefore("="))
        // 한글·공백·특수문자는 모두 퍼센트 인코딩
        val dname = pairs[2].substringAfter("=")
        assertTrue(dname.contains("%20"))
        assertFalse(dname.contains(" "))
        assertTrue(dname.contains("%26")) // &
        assertTrue(dname.contains("%3D")) // =
        assertTrue(dname.contains("%2B")) // +
        assertTrue(dname.contains("%23")) // #
        assertTrue(dname.contains("%25")) // %
        assertTrue(dname.contains("%28")) // (
        assertTrue(dname.contains("%2F")) // /
        // 디코딩하면 원래 이름으로 돌아온다
        assertEquals(tricky, java.net.URLDecoder.decode(dname, "UTF-8"))
    }

    @Test
    fun `encode 는 예약 문자를 모두 인코딩하고 비예약 문자는 그대로 둔다`() {
        assertEquals("A-Z_a.b~0", ExternalNavLauncher.encode("A-Z_a.b~0"))
        assertEquals("%20", ExternalNavLauncher.encode(" "))
        assertEquals("%26%3F%3D%23%25%2B%2F%3A%2C", ExternalNavLauncher.encode("&?=#%+/:,"))
        assertEquals("%EB%A7%8C%EC%88%98%EB%A1%9C", ExternalNavLauncher.encode("만수로"))
    }

    // ── 6. 경계값 — 빈 이름·줄바꿈·좌표 형식 ──────────────────────────────────

    @Test
    fun `이름이 비면 좌표 문자열로 채우고 줄바꿈과 탭은 공백으로 접는다`() {
        assertTrue(ExternalNavLauncher.naverRouteUrl(TravelMode.DRIVING, lat, lng, "   ")
            .contains("dname=37.4563000%2C126.7052000"))
        assertTrue(ExternalNavLauncher.tmapRouteUrl(lat, lng, "").contains("goalname=37.4563000%2C126.7052000"))
        val folded = ExternalNavLauncher.destinationName("만수로\n시청\t앞  역", lat, lng)
        assertEquals("만수로 시청 앞 역", folded)
        assertEquals("37.4563000,126.7052000", ExternalNavLauncher.destinationName("", lat, lng))
    }

    @Test
    fun `좌표는 소수점 7자리로 고정하고 Locale 과 무관하게 점을 쓴다`() {
        assertEquals("37.4563000", ExternalNavLauncher.coord(37.4563))
        assertEquals("126.7052000", ExternalNavLauncher.coord(126.7052))
        assertEquals("-33.8688000", ExternalNavLauncher.coord(-33.8688))
        // 같은 좌표라도 앱마다 좌표가 들어가는 자리(위경도 순서)가 다르다
        assertNotEquals(
            ExternalNavLauncher.tmapRouteUrl(lat, lng, name).substringAfter("goalx=").substringBefore("&"),
            ExternalNavLauncher.tmapRouteUrl(lat, lng, name).substringAfter("goaly=")
        )
    }

    // ── 7. 기본 연동 순정 앱 설정 ─────────────────────────────────────────────

    private fun memStore() = object : KeyValueStore {
        private val m = HashMap<String, String>()
        override fun getString(key: String, defaultValue: String?): String? = m[key] ?: defaultValue
        override fun contains(key: String): Boolean = m.containsKey(key)
        override fun putString(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        override fun keys(): Set<String> = m.keys.toSet()
    }

    @Test
    fun `기본 연동 순정 앱은 네이버지도이고 저장·복원된다`() {
        val store = memStore()
        assertEquals(PreferredMirrorApp.NAVER, PreferredMirrorAppSetting.DEFAULT)
        assertEquals(PreferredMirrorApp.NAVER, PreferredMirrorAppSetting.load(store))
        PreferredMirrorAppSetting.save(store, PreferredMirrorApp.TMAP)
        assertEquals(PreferredMirrorApp.TMAP, PreferredMirrorAppSetting.load(store))
        PreferredMirrorAppSetting.save(store, PreferredMirrorApp.KAKAO)
        assertEquals(PreferredMirrorApp.KAKAO, PreferredMirrorAppSetting.load(store))
        PreferredMirrorAppSetting.save(store, PreferredMirrorApp.NAVER)
        assertEquals(PreferredMirrorApp.NAVER, PreferredMirrorAppSetting.load(store))
        // 알 수 없는 값·대소문자는 기본값으로 안전하게 돌아간다
        assertEquals(PreferredMirrorApp.NAVER, PreferredMirrorApp.fromKey("unknown"))
        assertEquals(PreferredMirrorApp.TMAP, PreferredMirrorApp.fromKey(" TMAP "))
        assertEquals("preferred_mirror_app", PreferredMirrorAppSetting.KEY_PREFERRED_MIRROR_APP)
    }

    @Test
    fun `순정 앱 3종의 패키지와 폴백 패키지가 맞다`() {
        assertEquals("com.nhn.android.nmap", PreferredMirrorApp.NAVER.packageName)
        assertEquals("com.skt.tmap.ku", PreferredMirrorApp.TMAP.packageName)
        assertEquals("com.locnall.KimGiSa", PreferredMirrorApp.KAKAO.packageName)
        assertEquals(listOf("net.daum.android.map"), PreferredMirrorApp.KAKAO.fallbackPackages)
        assertEquals(listOf("com.locnall.KimGiSa", "net.daum.android.map"), PreferredMirrorApp.KAKAO.allPackages)
        assertEquals("네이버지도", PreferredMirrorApp.NAVER.labelKo)
        assertEquals("티맵", PreferredMirrorApp.TMAP.labelKo)
        assertEquals("카카오내비", PreferredMirrorApp.KAKAO.labelKo)
    }

    // ── 8. 원스톱 · 오디오 양보 정책 ──────────────────────────────────────────

    @Test
    fun `연동 ON 이면 오디오를 완전히 양보하고 OFF 면 기존 자체 내비를 그대로 쓴다`() {
        assertTrue(MirrorNavPolicy.shouldReleaseAudioForMirror(true))
        assertFalse(MirrorNavPolicy.shouldReleaseAudioForMirror(false))
        // 기존 v5.4 음소거 정책과 같은 조건
        assertTrue(MirrorNavPolicy.shouldReleaseAudioForMirror(true) == MirrorNavPolicy.muteSelfVoiceInMirrorMode(true))
    }

    @Test
    fun `길안내 시작 원스톱 연동은 연동 ON 이고 목적지가 있을 때만이다`() {
        assertTrue(MirrorNavPolicy.shouldHandOffToNative(mirrorOn = true, hasDestination = true))
        assertFalse(MirrorNavPolicy.shouldHandOffToNative(true, false))
        assertFalse(MirrorNavPolicy.shouldHandOffToNative(false, true))
        assertFalse(MirrorNavPolicy.shouldHandOffToNative(false, false))
        // 스위치를 켠 직후 목적지가 있으면 지금 넘길지 묻는다
        assertTrue(MirrorNavPolicy.shouldAskRelayOnEnable(true, true))
        assertFalse(MirrorNavPolicy.shouldAskRelayOnEnable(true, false))
        // 원스톱 3단계 순서 — ROKID 연결 → 오디오 양보 → 딥링크 실행
        assertEquals(3, MirrorNavPolicy.ONE_STOP_STEPS.size)
        assertTrue(MirrorNavPolicy.ONE_STOP_STEPS[0].contains("ROKID"))
        assertTrue(MirrorNavPolicy.ONE_STOP_STEPS[1].contains("양보"))
        assertTrue(MirrorNavPolicy.ONE_STOP_STEPS[2].contains("딥링크"))
    }

    @Test
    fun `원스톱 안내 문구에 앱 이름과 목적지 이름이 들어간다`() {
        assertEquals("네이버지도로 '인천광역시청' 길안내를 전달했습니다",
            MirrorNavPolicy.oneStopToast(PreferredMirrorApp.NAVER, "인천광역시청"))
        assertEquals("티맵으로 '서울역' 길안내를 전달했습니다",
            MirrorNavPolicy.oneStopToast(PreferredMirrorApp.TMAP, " 서울역 "))
        assertEquals("카카오내비로 '만수사거리' 길안내를 전달했습니다",
            MirrorNavPolicy.oneStopToast(PreferredMirrorApp.KAKAO, "만수사거리"))
        // 조사 선택 — 받침 있는 `티맵` 은 으로/이/을, 없는 `네이버지도`·`카카오내비` 는 로/가/를
        assertEquals("티맵으로", MirrorNavPolicy.appNameWithRo(PreferredMirrorApp.TMAP))
        assertEquals("네이버지도로", MirrorNavPolicy.appNameWithRo(PreferredMirrorApp.NAVER))
        assertEquals("티맵이", MirrorNavPolicy.appNameWithIga(PreferredMirrorApp.TMAP))
        assertEquals("카카오내비가", MirrorNavPolicy.appNameWithIga(PreferredMirrorApp.KAKAO))
        assertEquals("티맵을", MirrorNavPolicy.appNameWithObject(PreferredMirrorApp.TMAP))
        assertEquals("네이버지도를", MirrorNavPolicy.appNameWithObject(PreferredMirrorApp.NAVER))
        assertTrue(MirrorNavPolicy.notInstalledMessage(PreferredMirrorApp.NAVER).contains("네이버지도가"))
        assertTrue(MirrorNavPolicy.notInstalledMessage(PreferredMirrorApp.NAVER).contains("설치"))
        assertTrue(MirrorNavPolicy.relayPromptMessage(PreferredMirrorApp.KAKAO, "만수사거리").contains("만수사거리"))
        assertTrue(MirrorNavPolicy.relayPromptMessage(PreferredMirrorApp.KAKAO, "만수사거리").contains("카카오내비"))
    }
}
