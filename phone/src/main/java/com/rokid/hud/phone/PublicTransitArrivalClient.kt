package com.rokid.hud.phone

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 대중교통 실시간 도착 정보.
 *
 * 1) 버스 — 공공데이터포털(data.go.kr) 국토교통부 TAGO 오픈API
 *    · 승차 정류장 좌표 근처 정류소 조회:
 *      BusSttnInfoInqireService/getCrdntPrxmtSttnList?gpsLati=..&gpsLong=..
 *    · 정류소 도착 예정 정보:
 *      ArvlInfoInqireService/getSttnAcctoArvlPrearngeInfoList?cityCode=..&nodeId=..
 * 2) 지하철 — 서울 열린데이터광장 실시간 도착
 *    · swopenAPI.seoul.go.kr/api/subway/{key}/json/realtimeStationArrival/0/8/{역명}
 *
 * 모든 호출은 짧은 타임아웃으로 시도하고, 실패하면 null을 돌려 경로의 예정 시각으로 자연스럽게
 * 되돌아간다(fallback). 키는 폰에만 저장되고 안경으로 전송하지 않는다.
 */
object PublicTransitArrivalClient {

    private const val TAG = "TransitArrival"
    private const val TAGO_BASE = "https://apis.data.go.kr/1613000"
    /** v0.91 (#5): TAGO 버스 API 새 경로 — 옛 `BusSttnInfoInqireService`/`ArvlInfoInqireService` 는 2027-03-29 중지 예정. */
    internal const val TAGO_BUS_STOP_PATH = "$TAGO_BASE/BusSttnInfo/getCrdntPrxmtSttnList"
    internal const val TAGO_BUS_ARRIVAL_PATH = "$TAGO_BASE/ArvlInfo/getSttnAcctoArvlPrearngeInfoList"
    /** v0.91 (#5): 국토교통부(TAGO) 지하철정보 15098554 — 전국 역 시간표 기반 도착 예정(폴백). */
    internal const val TAGO_SUBWAY_INFO_BASE = "$TAGO_BASE/SubwayInfo"
    private const val SEOUL_BASE = "http://swopenAPI.seoul.go.kr/api/subway"
    private const val USER_AGENT = "RokidHudMaps-KR/2.1"
    private const val CONNECT_TIMEOUT = 4000
    private const val READ_TIMEOUT = 5000

    // ── BUS (TAGO) ────────────────────────────────────────────────────────

    /**
     * @param routeName 화면에 표시되는 노선 이름(예: "401", "간선 402", "광역 9401")
     * @return 예: "실시간 4분 후 도착 (3정거장 전)", 없으면 null
     */
    fun busArrival(lat: Double, lng: Double, routeName: String, serviceKey: String): String? {
        val key = serviceKey.trim()
        if (key.isBlank()) return null
        return try {
            val stop = nearestBusStop(lat, lng, key) ?: return null
            val arrivals = busArrivalsAt(stop.first, stop.second, key)
            if (arrivals.isEmpty()) return null
            val wanted = normalizeBusRoute(routeName)
            // 노선 번호가 일치하는 도착 정보만 사용한다(다른 노선 정보를 잘못 보여주지 않도록).
            // v6.2 P2-11/B01: 11-1 ≠ 111, N26 ≠ 26 — 숫자만 뽑지 않고 하이픈·영문을 보존한다.
            val exact = arrivals.filter { wanted.isNotEmpty() && normalizeBusRoute(it.first) == wanted }
            val match = (if (exact.isNotEmpty()) exact else {
                if (wanted.length >= 3 && wanted.all { it.isDigit() }) {
                    arrivals.filter { normalizeBusRoute(it.first).contains(wanted) }
                } else emptyList()
            }).minByOrNull { it.third } ?: return null
            val seconds = match.third
            val stopsLeft = match.second
            val mins = Math.round(seconds / 60.0).toInt()
            when {
                seconds <= 30 -> "실시간 곧 도착" + if (stopsLeft > 0) " (${stopsLeft}정거장 전)" else ""
                else -> "실시간 약 ${mins}분 후 도착" + if (stopsLeft > 0) " (${stopsLeft}정거장 전)" else ""
            }
        } catch (e: Exception) {
            Log.w(TAG, "버스 도착 조회 실패: ${e.message}")
            null
        }
    }

    /** 가장 가까운 정류소 (nodeId, cityCode) */
    private fun nearestBusStop(lat: Double, lng: Double, key: String): Pair<String, String>? {
        val q = "$TAGO_BUS_STOP_PATH" +
            "?serviceKey=${encodeKey(key)}&pageNo=1&numOfRows=10&_type=json" +
            "&gpsLati=$lat&gpsLong=$lng"
        val items = tagoItems(get(q))
        var best: Pair<String, String>? = null
        var bestDist = Double.MAX_VALUE
        for (item in items) {
            val nodeId = item.optString("nodeid", "").ifBlank { item.optString("nodeId", "") }
            val cityCode = item.optString("citycode", "").ifBlank { item.optString("cityCode", "") }
            if (nodeId.isBlank() || cityCode.isBlank()) continue
            val sLat = item.optString("gpslati", "").toDoubleOrNull() ?: lat
            val sLng = item.optString("gpslong", "").toDoubleOrNull() ?: lng
            val d = Math.abs(sLat - lat) + Math.abs(sLng - lng)
            if (d < bestDist) {
                bestDist = d
                best = Pair(nodeId, cityCode)
            }
        }
        return best
    }

    /**
     * v3.5: 버스 실시간 도착 **구조화 정보** — 가장 가까운 정류소에서 [routeName] 노선의 가장 빠른 도착.
     * 정류장/역 접근·도착·대기 시 조회해 [TransitArrivalRules] 로 음성·안경 HUD 문구를 만든다.
     */
    fun busArrivalInfo(lat: Double, lng: Double, routeName: String, serviceKey: String): TransitArrivalInfo? {
        val key = serviceKey.trim()
        if (key.isBlank()) return null
        return try {
            val stop = nearestBusStop(lat, lng, key) ?: return null
            val arrivals = busArrivalsAt(stop.first, stop.second, key)
            if (arrivals.isEmpty()) return null
            val wanted = normalizeBusRoute(routeName)
            val exact = arrivals.filter { wanted.isNotEmpty() && normalizeBusRoute(it.first) == wanted }
            val match = (if (exact.isNotEmpty()) exact else {
                if (wanted.length >= 3 && wanted.all { it.isDigit() }) {
                    arrivals.filter { normalizeBusRoute(it.first).contains(wanted) }
                } else emptyList()
            }).minByOrNull { it.third } ?: return null
            TransitArrivalInfo(
                kind = "bus",
                line = match.first.ifBlank { routeName },
                direction = "",
                etaSec = match.third.coerceAtLeast(0),
                stopsLeft = match.second
            )
        } catch (e: Exception) {
            Log.w(TAG, "버스 도착 조회 실패: ${e.message}")
            null
        }
    }

    /** (노선명, 남은 정거장 수, 도착까지 초) 목록 */
    private fun busArrivalsAt(nodeId: String, cityCode: String, key: String): List<Triple<String, Int, Int>> {
        val q = "$TAGO_BUS_ARRIVAL_PATH" +
            "?serviceKey=${encodeKey(key)}&pageNo=1&numOfRows=40&_type=json" +
            "&cityCode=$cityCode&nodeId=${URLEncoder.encode(nodeId, "UTF-8")}"
        val items = tagoItems(get(q))
        val out = ArrayList<Triple<String, Int, Int>>()
        for (item in items) {
            // v0.91 (#5): 새 경로 응답의 `routeNo`·`VehicleNo` 호환 필드도 읽는다.
            val routeNo = item.optString("routeno", "").ifBlank { item.optString("routeNo", "") }
                .ifBlank { item.optString("vehicleno", "") }.ifBlank { item.optString("vehicleNo", "") }
            val arrSec = item.optString("arrtime", "").toIntOrNull()
                ?: item.optInt("arrtime", -1).takeIf { it >= 0 }
                ?: continue
            val left = item.optString("arrprevstationcnt", "").toIntOrNull()
                ?: item.optInt("arrprevstationcnt", 0)
            out.add(Triple(routeNo, left, arrSec))
        }
        return out
    }

    private fun tagoItems(body: String): List<JSONObject> {
        val json = JSONObject(body)
        val header = json.optJSONObject("response")?.optJSONObject("header")
        val code = header?.optString("resultCode", "") ?: ""
        if (code.isNotBlank() && code != "00") {
            Log.w(TAG, "TAGO 오류 ${code}: ${header?.optString("resultMsg", "")}")
            return emptyList()
        }
        val itemsNode = json.optJSONObject("response")?.optJSONObject("body")?.opt("items") ?: return emptyList()
        val arr: JSONArray = when (itemsNode) {
            is JSONArray -> itemsNode
            is JSONObject -> {
                // v6.0 W1-10: TAGO 단일 item 응답 — items.item 이 객체 하나로 오는 경우도 처리
                itemsNode.optJSONArray("item")
                    ?: itemsNode.optJSONObject("item")?.let { JSONArray().put(it) }
                    ?: return listOfNotNull(itemsNode.takeIf { it.length() > 0 && it.optString("nodeid").isNotBlank() })
            }
            else -> return emptyList()
        }
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    // ── SUBWAY (서울 열린데이터광장) ──────────────────────────────────────

    /**
     * @param stationName 승차역 이름 (예: "시청", "강남역")
     * @param lineName    노선 이름 (예: "2호선", "수도권 2호선") — 있으면 같은 호선을 우선 선택
     * @return 예: "실시간 3분 후 도착 · 성수행", 없으면 null
     */
    fun subwayArrival(stationName: String, lineName: String, apiKey: String, direction: String = ""): String? {
        val key = apiKey.trim()
        if (key.isBlank()) return null
        val station = stationName.trim().removeSuffix("역")
        if (station.isBlank()) return null
        return try {
            val q = "$SEOUL_BASE/${URLEncoder.encode(key, "UTF-8")}/json/realtimeStationArrival/0/8/" +
                URLEncoder.encode(station, "UTF-8")
            val json = JSONObject(get(q))
            val list = json.optJSONArray("realtimeArrivalList") ?: run {
                val err = json.optJSONObject("errorMessage")?.optString("message", "") ?: ""
                if (err.isNotBlank()) Log.w(TAG, "서울 지하철 API: $err")
                return null
            }
            if (list.length() == 0) return null
            val lineNo = lineDigits(lineName)
            val candidates = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            val chosen = chooseSubwayCandidate(candidates, lineNo, direction)
            val msg = chosen.optString("arvlMsg2", "").trim().ifBlank {
                val sec = chosen.optString("barvlDt", "").toIntOrNull() ?: -1
                if (sec >= 0) "약 ${Math.round(sec / 60.0).toInt()}분 후 도착" else ""
            }
            if (msg.isBlank()) return null
            val dest = chosen.optString("bstatnNm", "").trim()
            if (dest.isNotBlank()) "실시간 $msg · ${dest}행" else "실시간 $msg"
        } catch (e: Exception) {
            Log.w(TAG, "지하철 도착 조회 실패: ${e.message}")
            null
        }
    }

    /**
     * v6.0 W1-09: 호선만 보고 첫 후보를 고르던 것을 **방향(상/하행·행선지)** 까지 대조해 고른다.
     * - 방향이 "상행/하행/내선/외선"이면 `updnLine` 과 비교
     * - 그 외(예: "인천")면 `bstatnNm`(행선지)과 서로 포함 관계인지 비교
     * - 일치 후보가 없으면 호선 일치 후보 중 첫 번째(기존 동작)로 폴백
     */
    internal fun chooseSubwayCandidate(
        candidates: List<JSONObject>,
        lineNo: String,
        direction: String
    ): JSONObject {
        val ofLine = candidates.filter { lineNo.isNotEmpty() && subwayIdMatches(it.optString("subwayId", ""), lineNo) }
            .ifEmpty { candidates }
        val d = direction.trim()
        if (d.isEmpty()) return ofLine.first()
        val label = d == "상행" || d == "하행" || d == "내선" || d == "외선"
        val matched = ofLine.firstOrNull { c ->
            val updn = c.optString("updnLine", "").trim()
            val dest = c.optString("bstatnNm", "").trim()
            // v6.1 N-12: updnLine 이 빈 문자열이면 "하행".contains("")==true 로 무조건 일치하던 오매칭 제거
            if (label) updn.isNotBlank() && (updn.contains(d) || d.contains(updn))
            else (dest.isNotBlank() && (dest.contains(d) || d.contains(dest))) || (updn.isNotBlank() && updn.contains(d))
        }
        return matched ?: ofLine.first()
    }

    /** 서울교통공사 1~9호선 코드(1001~1009)와 노선 이름("2호선")을 비교한다. */
    private fun subwayIdMatches(subwayId: String, digits: String): Boolean {
        if (subwayId.isBlank() || digits.isBlank()) return false
        val n = digits.toIntOrNull() ?: return false
        if (n !in 1..9) return false
        return subwayId == "100$n"
    }

    /**
     * v3.5: 지하철 실시간 도착 **구조화 정보** — [stationName] 역의 [lineName] 호선 첫 열차.
     * `barvlDt`(남은 초)를 쓰고, 없으면 `arvlMsg2`("3분 후", "전역 도착" …)를 해석한다.
     * 방면([TransitArrivalInfo.direction])은 API 의 행선지(`bstatnNm`)다 — 실제 안내에서는 노선의
     * `transitDirection`(ODsay `way` 등)이 있으면 그것을 우선한다.
     */
    fun subwayArrivalInfo(
        stationName: String,
        lineName: String,
        apiKey: String,
        direction: String = ""
    ): TransitArrivalInfo? {
        val key = apiKey.trim()
        if (key.isBlank()) return null
        val station = stationName.trim().removeSuffix("역")
        if (station.isBlank()) return null
        return try {
            val q = "$SEOUL_BASE/${URLEncoder.encode(key, "UTF-8")}/json/realtimeStationArrival/0/8/" +
                URLEncoder.encode(station, "UTF-8")
            val json = JSONObject(get(q))
            val list = json.optJSONArray("realtimeArrivalList") ?: run {
                val err = json.optJSONObject("errorMessage")?.optString("message", "") ?: ""
                if (err.isNotBlank()) Log.w(TAG, "서울 지하철 API: $err")
                return null
            }
            if (list.length() == 0) return null
            val lineNo = lineDigits(lineName)
            val candidates = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            val chosen = chooseSubwayCandidate(candidates, lineNo, direction)
            val sec = chosen.optString("barvlDt", "").toIntOrNull()
                ?: chosen.optString("arvlDt", "").toIntOrNull()
                ?: parseSubwayMessageSeconds(chosen.optString("arvlMsg2", ""))
                ?: return null
            TransitArrivalInfo(
                kind = "subway",
                line = lineName.trim().ifBlank { subwayIdLabel(chosen.optString("subwayId", "")) },
                direction = chosen.optString("bstatnNm", "").trim(),
                etaSec = sec.coerceAtLeast(0)
            )
        } catch (e: Exception) {
            Log.w(TAG, "지하철 도착 조회 실패: ${e.message}")
            null
        }
    }

    /**
     * v0.91 (#5): TAGO 지하철정보(15098554) **시간표 기반 도착 예정** 폴백 — 서울 API 미보유·실패·지원 밖 노선
     * (인천 1·2호선·부산·대전 등)용. 결과는 `timetableBased=true`(`시간표 기준` 라벨).
     * 1) GetKwrdFndSubwaySttnList 로 역 ID 추출 — 노선명이 일치하는 역을 우선한다.
     * 2) GetSubwaySttnAcctoSchdulList 로 오늘 요일구분(01 평일·02 토요일·03 일요일)·상하행별 시간표를 받아
     *    지금 이후 가장 가까운 도착 시간을 고른다.
     */
    fun subwayArrivalInfoTago(
        stationName: String,
        lineName: String,
        serviceKey: String,
        direction: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): TransitArrivalInfo? {
        val key = serviceKey.trim()
        if (key.isBlank()) return null
        val station = stationName.trim().removeSuffix("역").trim()
        if (station.isBlank()) return null
        return try {
            val sid = findTagoStationId(station, lineName, key) ?: return null
            val day = tagoDailyTypeCode(nowMs)
            val dirs = tagoUpDownCodes(direction)
            var bestSec = -1
            var bestEnd = ""
            for (ud in dirs) {
                val q = "$TAGO_SUBWAY_INFO_BASE/GetSubwaySttnAcctoSchdulList" +
                    "?serviceKey=${encodeKey(key)}&pageNo=1&numOfRows=500&_type=json" +
                    "&subwayStationId=${URLEncoder.encode(sid, "UTF-8")}&dailyTypeCode=$day&upDownTypeCode=$ud"
                val items = tagoItems(get(q))
                val times = items.map { it.optString("arrtime", "").ifBlank { it.optString("arrTime", "") } }
                val sec = nextTimetableEtaSeconds(times, nowMs)
                if (sec >= 0 && (bestSec < 0 || sec < bestSec)) {
                    bestSec = sec
                    bestEnd = items.minByOrNull { arrTimeToSeconds(it.optString("arrtime", it.optString("arrTime", "")), nowMs) ?: Int.MAX_VALUE }
                        ?.optString("endsubwaystationnm", "")?.ifBlank { "" }.orEmpty()
                }
            }
            if (bestSec < 0) return null
            TransitArrivalInfo(
                kind = "subway",
                line = lineName.trim().ifBlank { "지하철" },
                direction = direction.trim().ifBlank { bestEnd },
                etaSec = bestSec,
                timetableBased = true
            )
        } catch (e: Exception) {
            Log.w(TAG, "TAGO 지하철 시간표 조회 실패: ${e.message}")
            null
        }
    }

    private fun findTagoStationId(station: String, lineName: String, key: String): String? {
        val q = "$TAGO_SUBWAY_INFO_BASE/GetKwrdFndSubwaySttnList" +
            "?serviceKey=${encodeKey(key)}&pageNo=1&numOfRows=30&_type=json" +
            "&subwayStationName=${URLEncoder.encode(station, "UTF-8")}"
        val items = tagoItems(get(q))
        if (items.isEmpty()) return null
        val want = TransitArrivalRules.subwayLineLabel(lineName).replace(" ", "")
        val exact = items.filter { it.optString("subwayStationName", "").trim() == station }
        val pool = if (exact.isNotEmpty()) exact else items
        val lineMatch = pool.firstOrNull { it.optString("subwayRouteName", "").replace(" ", "").contains(want) && want.isNotBlank() }
        return (lineMatch ?: pool.first()).optString("subwayStationId", "").ifBlank { null }
    }

    /** v0.91 (#5): 요일구분코드 — 01 평일 · 02 토요일 · 03 일요일 (기기 지역 시간). */
    internal fun tagoDailyTypeCode(nowMs: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        return when (cal.get(java.util.Calendar.DAY_OF_WEEK)) {
            java.util.Calendar.SATURDAY -> "02"
            java.util.Calendar.SUNDAY -> "03"
            else -> "01"
        }
    }

    /** v0.91 (#5): 방면 문자열 → 상하행 코드 — `상행`→U, `하행`→D, 모르면 둘 다(U·D). */
    internal fun tagoUpDownCodes(direction: String): List<String> = when {
        direction.contains("상행") -> listOf("U")
        direction.contains("하행") -> listOf("D")
        else -> listOf("U", "D")
    }

    /** v0.91 (#5): `HHMMSS` 을 자정 기준 초로 — 형식이 틀리면 null. */
    internal fun hhmmssToSecond(raw: String?): Int? {
        val t = raw?.trim().orEmpty().filter { it.isDigit() }
        if (t.length < 4) return null
        val padded = if (t.length == 4) "$t" + "00" else t.take(6)
        val h = padded.substring(0, 2).toIntOrNull() ?: return null
        val m = padded.substring(2, 4).toIntOrNull() ?: return null
        val s = padded.substring(4, 6).toIntOrNull() ?: return null
        if (h !in 0..27 || m !in 0..59 || s !in 0..59) return null
        return h * 3600 + m * 60 + s
    }

    /** v0.91 (#5): 지금 시각(자정 기준 초) 이후 가장 가까운 나차 도착까지 남은 초. 없으면 -1. */
    internal fun nextTimetableEtaSeconds(times: List<String>, nowMs: Long): Int {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val nowSec = cal.get(java.util.Calendar.HOUR_OF_DAY) * 3600 + cal.get(java.util.Calendar.MINUTE) * 60 + cal.get(java.util.Calendar.SECOND)
        var best = Int.MAX_VALUE
        for (t in times) {
            val sec = hhmmssToSecond(t) ?: continue
            val diff = sec - nowSec
            if (diff in 0..(3 * 3600) && diff < best) best = diff
        }
        return if (best == Int.MAX_VALUE) -1 else best
    }

    private fun arrTimeToSeconds(raw: String, nowMs: Long): Int? {
        val sec = hhmmssToSecond(raw) ?: return null
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val nowSec = cal.get(java.util.Calendar.HOUR_OF_DAY) * 3600 + cal.get(java.util.Calendar.MINUTE) * 60 + cal.get(java.util.Calendar.SECOND)
        val diff = sec - nowSec
        return if (diff >= 0) diff else diff + 24 * 3600
    }

    /** 서울 지하철 응답의 `arvlMsg2`(예: `3분 후 (2번째 전역)`, `전역 도착`, `곧 도착`)을 초로 바꾼다. */
    private fun parseSubwayMessageSeconds(msg: String): Int? {
        val t = msg.trim()
        if (t.isEmpty()) return null
        val m = Regex("(\\d+)\\s*분").find(t)
        if (m != null) {
            val mins = m.groupValues[1].toIntOrNull() ?: return null
            val sec = Regex("(\\d+)\\s*초").find(t)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            return mins * 60 + sec
        }
        if (t.contains("곧") || t.contains("전역") || t.contains("도착")) return 30
        return null
    }

    /** 서울교통공사 호선 코드(1001~1009) → `1호선` … `9호선`. */
    private fun subwayIdLabel(subwayId: String): String {
        val n = subwayId.toIntOrNull() ?: return ""
        return if (n in 1001..1009) "${n - 1000}호선" else ""
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun encodeKey(key: String): String =
        if (key.contains("%")) key else URLEncoder.encode(key, "UTF-8")

    private fun routeDigits(name: String): String = name.filter { it.isDigit() }

    private fun lineDigits(name: String): String {
        val m = Regex("(\\d{1,2})\\s*호선").find(name)
        if (m != null) return m.groupValues[1]
        return name.filter { it.isDigit() }.take(2)
    }

    private fun get(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.bufferedReader(Charsets.UTF_8)?.readText() ?: ""
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * v6.2 P2-11 (B01): **버스 노선번호 정규화** — 지선 `11-1` 과 간선 `111`, 심야 `N26` 과 일반 `26` 이
 * 같은 노선으로 충돌하던 문제를 고친다.
 *  - 앞의 한글 접두어(`간선`·`지선`·`광역`·`심야` 등)를 떼고 숫자·영문·하이픈을 그대로 보존한다.
 *  - 공백·대소문자를 정리하고 앞의 0 은 뺘다.
 */
internal fun normalizeBusRoute(name: String): String {
    val tokens = name.trim().uppercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val withDigit = tokens.firstOrNull { tok -> tok.any { it.isDigit() } } ?: name
    val cleaned = withDigit.replace(Regex("[^0-9A-Z\\-]"), "").trim('-')
    return cleaned.trimStart('0').ifEmpty { cleaned }
}
