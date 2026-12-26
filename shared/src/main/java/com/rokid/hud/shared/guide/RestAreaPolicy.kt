package com.rokid.hud.shared.guide

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v0.70 (휴게소-01): **고속도로 휴게소 사전 안내** — 순수 계산.
 *
 * 출처: 한국도로공사 「휴게소정보」(공공데이터포털 15025446, 215행 위경도, 이용허락 제한 없음,
 *       데이터기준일자 2026-09-17). 앱 자산 `phone/src/main/assets/rest_areas_15025446.csv` 그대로 탑재.
 *
 *  - 고속도로 본선 주행 중 진행 방향(각도) 안의 다가오는 휴게소를 찾는다.
 *  - 안내 시점은 **속도별 탄력 거리**:
 *      사전 안내 — 60km/h 700m · 80km/h 1km · 100km/h 1.5km · 120km/h 2km (그 사이 선형 보간)
 *      직전 안내 — 60km/h 300m · 120km/h 500m (그 사이 선형 보간)
 *  - 같은 휴게소는 사전·직전 각 1회만 안내한다(중복 발화 방지).
 */
data class RestArea(
    val name: String,
    val roadName: String,
    val routeNo: String,
    /** 도로노선방향 — 상행 | 하행 */
    val direction: String,
    val lat: Double,
    val lng: Double,
    /** 일반휴게소 | 간이휴게소 */
    val kind: String
) {
    val key: String get() = "$name|${lat}|${lng}"
}

object RestAreaPolicy {
    const val DATASET_ID = "15025446"
    const val SOURCE = "한국도로공사 「휴게소정보」(공공데이터포털 15025446)"
    const val ASSET_FILE = "rest_areas_15025446.csv"

    /** 최대 탐색 거리(m) — 120km/h 사전 안내 2km 보다 넉넉히 */
    const val LOOKAHEAD_M = 3000.0
    /** 전방으로 보는 최대 각도(도) */
    const val AHEAD_HALF_ANGLE_DEG = 35.0

    /** 자산 CSV 파싱 — 헤더 1줄 + 215행. 좌표·이름이 없는 행은 건너뛴다. */
    fun parseCsv(text: String): List<RestArea> {
        val out = ArrayList<RestArea>()
        for ((idx, rawLine) in text.lines().withIndex()) {
            val line = rawLine.trim().trim('\uFEFF')
            if (line.isEmpty()) continue
            if (idx == 0 && line.contains("휴게소명")) continue
            val p = splitCsvLine(line)
            if (p.size < 8) continue
            val name = p[0].trim()
            val lat = p[5].trim().toDoubleOrNull() ?: continue
            val lng = p[6].trim().toDoubleOrNull() ?: continue
            if (lat !in 33.0..39.5 || lng !in 124.0..132.5) continue
            if (name.isEmpty()) continue
            out.add(RestArea(name, p[3].trim(), p[2].trim(), p[4].trim(), lat, lng, p[7].trim()))
        }
        return out
    }

    private fun splitCsvLine(line: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQuote = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuote && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> inQuote = !inQuote
                c == ',' && !inQuote -> { out.add(sb.toString()); sb.setLength(0) }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    /** 노선명 대조 — `영동선` vs `영동고속도로`/`영동` 같은 표기를 같은 노선으로 본다. */
    fun routeMatches(restRoadName: String, currentRoadName: String?): Boolean {
        val rest = restRoadName.replace(" ", "").replace("고속도로", "").removeSuffix("선")
        val key = HighwaySpeedLimitPolicy.routeKeyOfRoadName(currentRoadName).replace(" ", "")
        if (rest.isEmpty() || key.isEmpty()) return false
        if (rest == key || rest.startsWith(key) || key.startsWith(rest)) return true
        val alias = when {
            key == "평택파주" || key == "서울문산" -> "평택화성"
            key == "서울외곽순환" -> "수도권제1순환"
            key == "인천공항" || key == "인천국제공항" -> "인천국제공항"
            key == "용인서울" -> "용인서울"
            key == "광주원주" -> "제2영동"
            else -> ""
        }
        return alias.isNotEmpty() && rest.contains(alias)
    }

    /** 사전 안내 거리(m) — 60→700 · 80→1000 · 100→1500 · 120→2000 선형 보간. */
    fun advanceRangeM(speedKmh: Double): Double {
        val v = if (!speedKmh.isFinite() || speedKmh <= 0.0) 100.0 else speedKmh.coerceIn(40.0, 130.0)
        return when {
            v <= 80.0 -> 700.0 + (v - 60.0).coerceAtLeast(0.0) * 15.0     // 60→700, 80→1000
            v <= 100.0 -> 1000.0 + (v - 80.0) * 25.0                     // 80→1000, 100→1500
            v <= 120.0 -> 1500.0 + (v - 100.0) * 25.0                    // 100→1500, 120→2000
            else -> 2000.0
        }
    }

    /** 직전 안내 거리(m) — 60→300 · 120→500 선형 보간. */
    fun nearRangeM(speedKmh: Double): Double {
        val v = if (!speedKmh.isFinite() || speedKmh <= 0.0) 100.0 else speedKmh.coerceIn(60.0, 120.0)
        return 300.0 + (v - 60.0) / 60.0 * 200.0
    }

    data class Ahead(val area: RestArea, val distanceM: Double, val forwardM: Double)

    /** 휴게소 이름에서 `(강릉)`·`(인천)` 같은 괄호 꼬리표를 떼고 같은 시설 쌍을 맞추는 기본 이름. */
    fun baseName(name: String): String = name.substringBefore("(").trim()

    /**
     * v0.82 (#19 REST-AREA-DIRECTION-GUARD-01): 상·하행 방향 구분 —
     * 같은 도로·같은 이름(기본명)의 반대편 휴게소 쌍(`하행` 휴게소 → `상행` 휴게소 백터)을 이용한다.
     * 우측통행 도로에서 상행 차로에 있는 차는 반대 방향(하행) 휴게소를 왼쪽에, 상행 휴게소를 오른쪽에 본다.
     *  - cross(heading, 하행→상행) > 0 (백터가 왼쪽) → 지금 상행 주행
     *  - cross < 0 (백터가 오른쪽) → 지금 하행 주행
     * 쌍이 없거나 형상이 도로와 나란하지 않으면(직각이 아님) null — 기존(방향 구분 없는) 동작 폴백.
     */
    fun travelDirectionLabel(
        carLat: Double,
        carLng: Double,
        headingDeg: Float?,
        roadName: String?,
        areas: List<RestArea>
    ): String? {
        if (headingDeg == null || !headingDeg.isFinite()) return null
        val onRoad = areas.filter { routeMatches(it.roadName, roadName) }
        if (onRoad.isEmpty()) return null
        // 가까운 휴게소 쌍 찾기 — 같은 기본 이름·도로에 상행·하행이 둘 다 있는 것
        var bestPair: Pair<RestArea, RestArea>? = null
        var bestD = Double.MAX_VALUE
        for (a in onRoad) {
            if (a.direction.trim() != "상행") continue
            val twin = onRoad.firstOrNull { it !== a && it.direction.trim() == "하행" && baseName(it.name) == baseName(a.name) } ?: continue
            val d = minOf(havM(carLat, carLng, a.lat, a.lng), havM(carLat, carLng, twin.lat, twin.lng))
            if (d < bestD) { bestD = d; bestPair = Pair(a, twin) }
        }
        val (up, down) = bestPair ?: return null
        val cosLat = cos(Math.toRadians(carLat))
        val vx = (up.lng - down.lng) * 111_320.0 * cosLat   // 하행 → 상행 (동 +x)
        val vy = (up.lat - down.lat) * 111_320.0             // 북 +y
        val vLen = kotlin.math.hypot(vx, vy)
        if (vLen < 20.0) return null
        val hx = sin(Math.toRadians(headingDeg.toDouble()))
        val hy = cos(Math.toRadians(headingDeg.toDouble()))
        val dot = (hx * vx + hy * vy) / vLen
        // 도로와 거의 나란한 쌍(진행 방향과 평행)이면 좌우 판정을 믿지 않는다
        if (abs(dot) > 0.85) return null
        val cross = hx * vy - hy * vx
        if (abs(cross) < 1e-6) return null
        // V(하행→상행)가 진행 방향의 왼쪽(cross>0)이면 우리는 하행 차로에 있다(우측통행: 내 차로 옆 오른쪽이 내 방향 휴게소)
        return if (cross > 0.0) "하행" else "상행"
    }

    /** 진행 방향 안에서 가장 가까운 휴게소 — 도로명이 일치하면 우선한다. 없으면 null.
     *  v0.82 (#19): [directionLabel] 이 있으면 같은 방향(상행/하행) 휴게소만 후보로 본다(반대편 휴게소 오안내 차단). */
    fun nearestAhead(
        areas: List<RestArea>,
        lat: Double,
        lng: Double,
        headingDeg: Float?,
        roadName: String?,
        directionLabel: String? = null
    ): Ahead? {
        if (areas.isEmpty()) return null
        var best: Ahead? = null
        var bestScore = Double.MAX_VALUE
        for (a in areas) {
            val dir = a.direction.trim()
            if (directionLabel != null && (dir == "상행" || dir == "하행") && dir != directionLabel) continue
            val d = havM(lat, lng, a.lat, a.lng)
            if (d > LOOKAHEAD_M || d < 1.0) continue
            val sameRoad = routeMatches(a.roadName, roadName)
            if (roadName?.isNotBlank() == true && !sameRoad) {
                // 도로명이 다른 휴게소는 아주 가까운 경우(100m 내)만 허용
                if (d > 100.0) continue
            }
            val forward: Double
            if (headingDeg != null && headingDeg.isFinite()) {
                val b = bearing(lat, lng, a.lat, a.lng)
                val ang = angleDeltaDeg(b, headingDeg.toDouble())
                if (ang > AHEAD_HALF_ANGLE_DEG) continue
                forward = d * cos(Math.toRadians(ang))
                if (forward <= 0.0) continue
            } else {
                forward = d
            }
            // 같은 도로 우선, 그다음 전방 거리
            val score = forward + (if (sameRoad) 0.0 else 500.0)
            if (score < bestScore) {
                bestScore = score
                best = Ahead(a, d, forward)
            }
        }
        return best
    }

    /** 사전 안내 문구 — 예: `약 1.5킬로미터 앞에 횡성휴게소가 있습니다.` */
    fun advanceText(name: String, distM: Double): String {
        val d = distancePhrase(distM)
        return "약 $d 앞에 ${name.ifBlank { "휴게소" }}가 있습니다."
    }

    /** 직전 안내 문구 — 예: `곧 횡성휴게소입니다. 400미터 앞입니다.` */
    fun nearText(name: String, distM: Double): String {
        val d = distancePhrase(distM)
        return "곧 ${name.ifBlank { "휴게소" }}입니다. $d 앞입니다."
    }

    /** 안경·폰 표시 한 줄 — 예: `횡성휴게소 1.2km` (1km 미만은 `450m`) — 이모지 없이 단색 HUD 글꼴 안전 */
    fun displayText(name: String, distM: Double): String {
        if (name.isBlank() || !distM.isFinite() || distM < 0.0) return ""
        val rounded = ((distM.coerceAtLeast(0.0) + 50.0) / 100.0).toInt() * 100
        val dist = if (rounded >= 1000) {
            if (rounded % 1000 == 0) "${rounded / 1000}km"
            else String.format(java.util.Locale.US, "%.1fkm", rounded / 1000.0)
        } else "${rounded.coerceAtLeast(50)}m"
        return "$name $dist"
    }

    private fun distancePhrase(meters: Double): String {
        if (!meters.isFinite()) return ""
        val rounded = ((meters.coerceAtLeast(0.0) + 50.0) / 100.0).toInt() * 100
        if (rounded >= 1000) {
            return if (rounded % 1000 == 0) "${rounded / 1000}킬로미터"
            else String.format(java.util.Locale.US, "%.1f킬로미터", rounded / 1000.0)
        }
        return "${rounded.coerceAtLeast(50)}미터"
    }

    private fun angleDeltaDeg(a: Double, b: Double): Double {
        val d = ((a - b) % 360.0 + 540.0) % 360.0 - 180.0
        return abs(d)
    }

    private fun havM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val x = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return r * 2 * kotlin.math.asin(kotlin.math.sqrt(x))
    }

    private fun bearing(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLng = Math.toRadians(lng2 - lng1)
        val y = sin(dLng) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLng)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }
}
