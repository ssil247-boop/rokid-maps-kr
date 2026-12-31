package com.rokid.hud.shared.guide

/**
 * v0.92 (#3 NEARBY-LANDMARK-AND-NATIONAL-ADMIN-RENAME-01): **전국 행정구역·명칭 변경(2023~2026) 현행화 정책** — 순수 Kotlin.
 *
 * 외부 API(TMAP/네이버/ODsay/OSM)가 구 명칭을 돌려줄 때 **좌표·시도 문맥 가드 안에서만** 현행 명칭으로 바꾼다.
 *  - 인천광역시 (2026-07-01): `중구`(내륙)+`동구` → `제물포구`, `중구`(영종·운서·용유) → `영종구`,
 *    `서구`(아라뱃길 남부) → `서해구`, `서구`(아라뱃길 북부) → `검단구`
 *  - 전남광주통합특별시 (2026-07-01): `광주광역시`·`전라남도` → `전남광주통합특별시`
 *  - 화성시 일반구 4곳 (2026-02-01): `화성시` → `화성시 만세구/효행구/병점구/동탄구` (좌표 구역으로 판정)
 *  - 안양시 행정동 (2026-07-01): `안양8동` → `명학동`, `안양9동` → `병목안동`
 *  - 기존 개편분: `전라북도` → `전북특별자치도`, `강원도` → `강원특별자치도`, `군위군` → `대구 군위군`
 *
 * **동명 타 지역 보호**: `서구`·`동구`·`중구` 는 대전·광주·대구·부산 등에도 있는 이름이라
 *  - 텍스트에 `인천` 이 있거나, 좌표가 인천 권역(또는 시도 문맥이 인천)일 때만 바꾼다. 그 밖은 원문 그대로 돌려준다.
 *
 * 화성시 4개 구의 경계는 공개된 구 획정 좌표가 없어 **대략 구역**으로 가른다(동탄·병점은 시가지 좌표,
 * 나머지는 북부=효행구·남서부=만세구). 이름을 지어내는 용도가 아니라, 이미 존재하는 `화성시` 표기를
 * 어느 구 이름으로 현행화할지 고르는 가드일 뿐이다.
 */
object AdminRegionRenamePolicy {

    // ── 좌표 권역(대략 경계) ─────────────────────────────────────────────
    /** 인천광역시 권역(영종·강화 서부 포함) */
    private fun inIncheonBox(lat: Double, lng: Double): Boolean =
        lat in 37.25..37.75 && lng in 126.30..126.90

    /** 인천 중구 영종·운서·용유(섬) — 서쪽 섬 좌표 */
    private fun isYeongjong(lat: Double, lng: Double): Boolean =
        lat in 37.36..37.58 && lng in 126.30..126.615

    /**
     * 아라뱃길 대략 경계선 — 서쪽 끝(원창동 37.556, 126.598) → 동쪽 끝(37.585, 126.80) 직선.
     * 경계선보다 북쪽이면 검단구, 남쪽이면 서해구.
     */
    private fun northOfAra(lat: Double, lng: Double): Boolean {
        val x = lng.coerceIn(126.55, 126.85)
        val boundaryLat = 37.556 + (x - 126.598) * 0.16
        return lat > boundaryLat
    }

    private fun inHwaseongBox(lat: Double, lng: Double): Boolean =
        lat in 36.95..37.32 && lng in 126.65..127.25

    private fun hwaseongGu(lat: Double, lng: Double): String = when {
        // 동탄 신도시(동쪽)
        lat in 37.13..37.26 && lng >= 127.02 -> "동탄구"
        // 병점·진안(동탄 서쪽)
        lat in 37.18..37.27 && lng in 126.95..127.02 -> "병점구"
        // 봉담·기배·화산·매송·비봉 등 북부
        lat >= 37.18 -> "효행구"
        // 남양·송산·서신·마도·팔탄·향남·우정·장안·양감·정남 등 남서부
        else -> "만세구"
    }

    /** 시도 문맥 문자열(예: `인천광역시`, `경기도 화성시`) 판정. */
    private fun provinceSaysIncheon(province: String): Boolean = province.contains("인천")
    private fun provinceSaysHwaseong(province: String): Boolean = province.contains("화성")

    // `(?<![가-힣])` — `강동구`·`광주 서구` 같은 다른 도시/합성어의 뒷부분을 건드리지 않는다
    private val RE_INCHEON_SEOGU_CHEONG = Regex("(?<![가-힣])서구청")
    private val RE_INCHEON_DONGGU_CHEONG = Regex("(?<![가-힣])동구청")
    private val RE_INCHEON_JUNGGU_CHEONG = Regex("(?<![가-힣])중구청")
    private val RE_INCHEON_SEOGU = Regex("(?<![가-힣])서구(?=역|\\s|$|[),·/]|방면|방향|까지|에서)")
    private val RE_INCHEON_DONGGU = Regex("(?<![가-힣])동구(?=역|\\s|$|[),·/]|방면|방향|까지|에서)")
    private val RE_INCHEON_JUNGGU = Regex("(?<![가-힣])중구(?=역|\\s|$|[),·/]|방면|방향|까지|에서)")

    /** 인천 구 명칭 현행화(가드 통과 시에만). */
    private fun renameIncheon(text: String, lat: Double, lng: Double, province: String): String {
        val hasCoords = lat.isFinite() && lng.isFinite() && lat != 0.0 && lng != 0.0
        val allowed = (hasCoords && inIncheonBox(lat, lng)) || provinceSaysIncheon(province) || text.contains("인천")
        if (!allowed) return text
        // `인천서구` 처럼 붙여 쓴 표기도 경계 가드에 걸리도록 띄어 쓴 형태로 맞춘다
        var out = text.replace("인천서구", "인천 서구")
            .replace("인천동구", "인천 동구")
            .replace("인천중구", "인천 중구")
        // 서구 → 서해구(남부) / 검단구(북부). 좌표를 모르면 아라뱃길 남부(서구청 소재지) 로 본다.
        val seoGu = if (hasCoords && inIncheonBox(lat, lng)) {
            if (northOfAra(lat, lng)) "검단구" else "서해구"
        } else "서해구"
        out = RE_INCHEON_SEOGU_CHEONG.replace(out) { "${seoGu}청" }
        out = RE_INCHEON_SEOGU.replace(out, seoGu)
        // 동구 → 제물포구
        out = RE_INCHEON_DONGGU_CHEONG.replace(out, "제물포구청")
        out = RE_INCHEON_DONGGU.replace(out, "제물포구")
        // 중구 → 내륙 제물포구 / 영종섬 영종구
        val jungGu = if (hasCoords && inIncheonBox(lat, lng) && isYeongjong(lat, lng)) "영종구" else "제물포구"
        out = RE_INCHEON_JUNGGU_CHEONG.replace(out) { "${jungGu}청" }
        out = RE_INCHEON_JUNGGU.replace(out, jungGu)
        return out
    }

    /** 화성시 → 화성시 ○○구 (좌표/시도 가드 통과 시에만). `화성시청` 은 시청 이름이라 그대로 둔다. */
    private fun renameHwaseong(text: String, lat: Double, lng: Double, province: String): String {
        if (!text.contains("화성시")) return text
        val hasCoords = lat.isFinite() && lng.isFinite() && lat != 0.0 && lng != 0.0
        val allowed = (hasCoords && inHwaseongBox(lat, lng)) || provinceSaysHwaseong(province)
        if (!allowed) return text
        val gu = if (hasCoords && inHwaseongBox(lat, lng)) hwaseongGu(lat, lng) else return text
        // 이미 구 이름이 붙어 있으면 그대로
        if (Regex("화성시\\s*(?:만세구|효행구|병점구|동탄구)").containsMatchIn(text)) return text
        // `화성시청` 은 시청 이름이라 보호하고, 그 밖의 `화성시` 만 구 이름을 붙인다
        return text.replace("화성시청", "\u0000")
            .replace("화성시", "화성시 $gu")
            .replace("\u0000", "화성시청")
    }

    /**
     * 행정구역·명칭을 현행화한다.
     *
     * @param text 표시/음성 문구(방면 라벨·안내문·랜드마크·도로명·주소 등)
     * @param lat 기준 좌표(차량·회전 지점) — 모르면 NaN(좌표 가드가 필요한 이름은 바꾸지 않는다)
     * @param lng 기준 좌표
     * @param province 시도 문맥 문자열(예: `인천광역시`, `경기도 화성시`) — 모르면 빈 문자열
     */
    fun rename(
        text: String?,
        lat: Double = Double.NaN,
        lng: Double = Double.NaN,
        province: String = ""
    ): String {
        var out = text?.trim().orEmpty()
        if (out.isEmpty()) return ""
        val p = province.trim()

        // ── 전국 단위 개편(이름이 전국에서 하나뿐 — 좌표 가드 없이도 안전) ──
        out = out.replace("광주광역시", "전남광주통합특별시")
        out = out.replace("전라남도", "전남광주통합특별시")
        out = out.replace("전라북도", "전북특별자치도")
        out = out.replace("강원도", "강원특별자치도")
        out = out.replace("안양8동", "명학동").replace("안양9동", "병목안동")
        // 군위군 → 대구 군위군 (이미 `대구 군위군` 이면 중복 접두 금지)
        out = Regex("(?<!대구 )군위군").replace(out, "대구 군위군")

        // ── 좌표·시도 가드가 필요한 개편 ──
        out = renameIncheon(out, lat, lng, p)
        out = renameHwaseong(out, lat, lng, p)
        return out
    }

    /**
     * 화성시 좌표의 구 이름(테스트·검증용) — 화성시 권역 밖이면 빈 문자열.
     */
    fun hwaseongDistrictOf(lat: Double, lng: Double): String =
        if (lat.isFinite() && lng.isFinite() && inHwaseongBox(lat, lng)) hwaseongGu(lat, lng) else ""

    /** 인천 서구 좌표가 북부(검단구)인가 — 화성 등 다른 지역이면 null. */
    fun incheonSeoDistrictOf(lat: Double, lng: Double): String? =
        if (lat.isFinite() && lng.isFinite() && inIncheonBox(lat, lng)) {
            if (northOfAra(lat, lng)) "검단구" else "서해구"
        } else null
}
