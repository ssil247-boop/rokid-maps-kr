package com.rokid.hud.phone

import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * v5.5: **순정 내비 공식 딥링크 빌더** — 안드로이드에 의존하지 않는 순수 Kotlin.
 *
 * 목적지 좌표·이름과 이동수단(차량·대중교통·도보·자전거)을 채워 순정 내비 앱의 공식 URL Scheme 을 만든다.
 * **접근성 서비스·화면 크롤링 없음** — 앱이 공개한 URL Scheme 으로 목적지를 넘기는 것만 한다.
 *
 * 공식 스펙 확인 (2026-12-19):
 * - 네이버지도 — NAVER Cloud 「지도 앱 연동 URL Scheme」 공식 문서
 *   `nmap://route/{car|public|walk|bicycle}?dlat=&dlng=&dname=&appname=` · `nmap://navigation?...` · `nmap://map?appname=`
 *   (`appname` 은 모든 URL 에 반드시 포함 — 호출한 앱의 applicationId)
 * - 카카오맵 — KakaoMaps SDK Android v2 「URL Scheme」 공식 문서
 *   `kakaomap://route?ep={lat},{lng}&by={car|publictransit|foot|bicycle}` · `kakaomap://open`
 * - 티맵 — 공개 공식 문서가 없어 커뮤니티에서 Android 에서 동작한다고 알려진 형식을 쓴다
 *   `tmap://route?goalname={이름}&goalx={경도}&goaly={위도}` (x=경도, y=위도 — 순서 주의)
 * - 카카오내비 — 카카오모빌리티가 공식 URL Scheme 을 제공하지 않는다고 답변(카카오 데브톡).
 *   널리 쓰이는 `kakaonavi://navigate?...` 를 먼저 시도하고, 앱이 없거나 실패하면
 *   공식 카카오맵 스킴으로 안전하게 폴백한다.
 */
object ExternalNavLauncher {

    const val NAVER_PACKAGE = "com.nhn.android.nmap"
    const val TMAP_PACKAGE = "com.skt.tmap.ku"
    const val KAKAO_NAVI_PACKAGE = "com.locnall.KimGiSa"
    const val KAKAO_MAP_PACKAGE = "net.daum.android.map"

    /** `appname` 파라미터 기본값 — Balni 내비 폰 앱의 applicationId. */
    const val DEFAULT_APPNAME = "com.rokid.hud.phone"

    /** 지원하는 순정 내비 패키지 4종(알림 연동 대상과 동일). */
    val SUPPORTED_PACKAGES: List<String> = listOf(NAVER_PACKAGE, TMAP_PACKAGE, KAKAO_NAVI_PACKAGE, KAKAO_MAP_PACKAGE)

    // ── 경로(길안내) 딥링크 ──────────────────────────────────────────────────

    /**
     * 목적지·이동수단을 채운 딥링크 후보 목록 — **앞에서부터 시도**하고 실패하면 다음 URL 로 폴백한다.
     * 네이버지도·티맵은 1개, 카카오내비는 `kakaonavi://` → 공식 `kakaomap://route` 2개.
     */
    fun routeUrls(
        app: PreferredMirrorApp,
        lat: Double,
        lng: Double,
        name: String,
        mode: TravelMode,
        appName: String = DEFAULT_APPNAME
    ): List<String> = when (app) {
        PreferredMirrorApp.NAVER -> listOf(naverRouteUrl(mode, lat, lng, name, appName))
        PreferredMirrorApp.TMAP -> listOf(tmapRouteUrl(lat, lng, name))
        PreferredMirrorApp.KAKAO -> listOf(kakaoNaviUrl(lat, lng, name), kakaoMapRouteUrl(lat, lng, mode))
    }

    /** 1순위 딥링크 URL. */
    fun routeUrl(
        app: PreferredMirrorApp,
        lat: Double,
        lng: Double,
        name: String,
        mode: TravelMode,
        appName: String = DEFAULT_APPNAME
    ): String = routeUrls(app, lat, lng, name, mode, appName).first()

    /** 네이버지도 공식 길찾기 — `nmap://route/{car|public|walk|bicycle}`. */
    fun naverRouteUrl(
        mode: TravelMode,
        lat: Double,
        lng: Double,
        name: String,
        appName: String = DEFAULT_APPNAME
    ): String {
        val path = when (mode) {
            TravelMode.DRIVING -> "car"
            TravelMode.TRANSIT -> "public"
            TravelMode.WALKING -> "walk"
            TravelMode.BICYCLE -> "bicycle"
        }
        val dname = destinationName(name, lat, lng)
        return "nmap://route/$path?dlat=${coord(lat)}&dlng=${coord(lng)}" +
            "&dname=${encode(dname)}&appname=${encode(appName)}"
    }

    /** 네이버지도 공식 내비게이션 — `nmap://navigation` (길찾기 화면 없이 바로 안내). */
    fun naverNavigationUrl(
        lat: Double,
        lng: Double,
        name: String,
        appName: String = DEFAULT_APPNAME
    ): String {
        val dname = destinationName(name, lat, lng)
        return "nmap://navigation?dlat=${coord(lat)}&dlng=${coord(lng)}" +
            "&dname=${encode(dname)}&appname=${encode(appName)}"
    }

    /** 티맵 — `tmap://route?goalname=&goalx={경도}&goaly={위도}` (x=경도, y=위도). */
    fun tmapRouteUrl(lat: Double, lng: Double, name: String): String {
        val goalname = destinationName(name, lat, lng)
        return "tmap://route?goalname=${encode(goalname)}&goalx=${coord(lng)}&goaly=${coord(lat)}"
    }

    /** 카카오내비 — 비공식(공식 URL Scheme 없음). `kakaonavi://navigate?name=&x={경도}&y={위도}`. */
    fun kakaoNaviUrl(lat: Double, lng: Double, name: String): String {
        val dest = destinationName(name, lat, lng)
        return "kakaonavi://navigate?name=${encode(dest)}&x=${coord(lng)}&y=${coord(lat)}&coord_type=wgs84"
    }

    /** 카카오맵 공식 길찾기 폴백 — `kakaomap://route?ep={위도},{경도}&by={car|publictransit|foot|bicycle}`. */
    fun kakaoMapRouteUrl(lat: Double, lng: Double, mode: TravelMode): String {
        val by = when (mode) {
            TravelMode.DRIVING -> "car"
            TravelMode.TRANSIT -> "publictransit"
            TravelMode.WALKING -> "foot"
            TravelMode.BICYCLE -> "bicycle"
        }
        return "kakaomap://route?ep=${coord(lat)},${coord(lng)}&by=$by"
    }

    // ── 목적지 없이 앱만 바로 열기 ───────────────────────────────────────────

    /** 목적지 없이 순정 내비 앱의 메인 화면을 여는 딥링크 후보(앞에서부터 시도). */
    fun mainUrls(app: PreferredMirrorApp, appName: String = DEFAULT_APPNAME): List<String> = when (app) {
        PreferredMirrorApp.NAVER -> listOf("nmap://map?appname=${encode(appName)}")
        PreferredMirrorApp.TMAP -> listOf("tmap://")
        PreferredMirrorApp.KAKAO -> listOf("kakaonavi://", "kakaomap://open")
    }

    /** 1순위 메인 화면 딥링크. */
    fun mainUrl(app: PreferredMirrorApp, appName: String = DEFAULT_APPNAME): String =
        mainUrls(app, appName).first()

    // ── 유틸 ─────────────────────────────────────────────────────────────────

    /** 위도·경도 — 소수점 7자리(약 1cm). Locale 고정으로 `,` 소수점이 섞이지 않게 한다. */
    fun coord(v: Double): String = String.format(Locale.US, "%.7f", v)

    /**
     * 목적지 이름이 비어 있으면 좌표 문자열을 쓴다(딥링크의 이름 파라미터가 빈 값이 되지 않게).
     * 줄바꿈·탭은 공백 하나로 접는다.
     */
    fun destinationName(name: String, lat: Double, lng: Double): String {
        val cleaned = name.replace(Regex("[\\r\\n\\t]+"), " ").replace(Regex(" {2,}"), " ").trim()
        return cleaned.ifEmpty { "${coord(lat)},${coord(lng)}" }
    }

    /**
     * RFC 3986 퍼센트 인코딩 — 공백은 `%20`, UTF-8 바이트.
     * 예약 문자(`&`, `=`, `?`, `#`, `%`, `+`, `/`)와 한글을 모두 인코딩해 URL 이 깨지지 않게 한다.
     */
    fun encode(s: String): String {
        val bytes = s.toByteArray(StandardCharsets.UTF_8)
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '~') {
                sb.append(ch)
            } else {
                sb.append('%')
                sb.append("0123456789ABCDEF"[c shr 4])
                sb.append("0123456789ABCDEF"[c and 0x0F])
            }
        }
        return sb.toString()
    }
}
