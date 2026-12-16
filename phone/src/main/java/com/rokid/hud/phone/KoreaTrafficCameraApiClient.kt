package com.rokid.hud.phone

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 공공데이터포털 「전국무인교통단속카메라표준데이터」 오픈API 클라이언트 (보완용).
 *
 * - 내장 경찰청 공식 DB([KoreaSpeedCameraDb])가 항상 1차 소스다. 이 API 는 앱에 내장한 스냅샷보다
 *   최신 데이터를 보완 병합하기 위한 선택 경로다.
 * - 요청: `https://api.data.go.kr/openapi/tn_pubr_public_unmanned_traffic_camera_api`
 *   `?serviceKey=...&pageNo=1&numOfRows=1000&type=json`
 * - 사용자가 공공데이터포털 키([RouteApiKeys.dataGoKrKey])를 갖고 있고, 이 API 활용신청이
 *   되어 있어 성공(resultCode=00)하면 페이지를 받아 [KoreaSpeedCameraDb.mergeFromApi] 로 병합한다.
 *   미신청·키 오류·네트워크 실패면 조용히 로그만 남기고 내장 DB 를 그대로 쓴다.
 * - 호출 제한을 지키기 위해 하루 1회만 동기화 시도하고, Wi-Fi(비과금)가 아닐 때는 첫 페이지만 받는다.
 */
object KoreaTrafficCameraApiClient {

    private const val TAG = "KoreaCameraApi"
    private const val BASE_URL =
        "https://api.data.go.kr/openapi/tn_pubr_public_unmanned_traffic_camera_api"
    private const val PAGE_SIZE = 1000
    private const val MAX_PAGES = 60
    private const val SYNC_INTERVAL_MS = 24L * 60 * 60 * 1000
    private const val FAIL_RETRY_MS = 6L * 60 * 60 * 1000
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val PREFS = "rokid_camera_api_prefs"
    private const val KEY_LAST_SYNC = "last_full_sync_ms"
    private const val KEY_LAST_ATTEMPT = "last_attempt_ms"

    data class ApiPage(
        val ok: Boolean,
        val items: List<SpeedCamera>,
        val totalCount: Int,
        val message: String
    )

    /** 서비스에 내장 DB 가 있으면 최신 API 데이터를 보완 병합한다(백그라운드 스레드에서 호출). */
    fun syncIfNeeded(context: Context, db: KoreaSpeedCameraDb) {
        val key = try { RouteApiSettings.load(context).dataGoKrKey } catch (_: Exception) { "" }
        if (key.isBlank()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastAttempt = prefs.getLong(KEY_LAST_ATTEMPT, 0L)
        if (now - lastAttempt < FAIL_RETRY_MS) return
        val lastSync = prefs.getLong(KEY_LAST_SYNC, 0L)
        if (lastSync > 0L && now - lastSync < SYNC_INTERVAL_MS) return
        prefs.edit().putLong(KEY_LAST_ATTEMPT, now).apply()

        val first = fetchPage(key, 1, PAGE_SIZE)
        if (!first.ok) {
            Log.w(TAG, "공공데이터 단속카메라 API 사용 불가 — 내장 경찰청 DB 계속 사용: ${first.message}")
            return
        }
        val unmetered = isUnmetered(context)
        val pages = if (unmetered) {
            ((first.totalCount + PAGE_SIZE - 1) / PAGE_SIZE).coerceIn(1, MAX_PAGES)
        } else {
            1
        }
        val collected = ArrayList<SpeedCamera>(pages * PAGE_SIZE)
        collected.addAll(first.items)
        var allOk = true
        for (p in 2..pages) {
            val page = fetchPage(key, p, PAGE_SIZE)
            if (!page.ok) {
                allOk = false
                Log.w(TAG, "단속카메라 API $p 페이지 실패: ${page.message}")
                break
            }
            collected.addAll(page.items)
        }
        val changed = db.mergeFromApi(collected)
        if (pages >= 1) {
            prefs.edit().putLong(KEY_LAST_SYNC, now).apply()
        }
        Log.i(
            TAG,
            "단속카메라 API 보완: ${collected.size}행 수신(${pages}페이지, 전체 ${first.totalCount}), " +
                "${changed}곳 병합/갱신, 내장 DB ${db.count}곳" + if (allOk) "" else " (일부 페이지만)"
        )
    }

    /** 한 페이지 조회. 실패(미신청 에러코드 포함)해도 예외를 던지지 않고 [ApiPage.ok]=false 로 돌려준다. */
    fun fetchPage(serviceKey: String, pageNo: Int, numOfRows: Int = PAGE_SIZE): ApiPage {
        val key = serviceKey.trim()
        if (key.isBlank()) return ApiPage(false, emptyList(), 0, "공공데이터 키 없음")
        val encodedKey = if (key.contains("%")) key else URLEncoder.encode(key, "UTF-8")
        val url = "$BASE_URL?serviceKey=$encodedKey&pageNo=$pageNo&numOfRows=$numOfRows&type=json"
        return try {
            val body = get(url)
            val root = JSONObject(body)
            val response = root.optJSONObject("response")
            val header = response?.optJSONObject("header")
            val code = header?.optString("resultCode", "") ?: ""
            val msg = header?.optString("resultMsg", "") ?: ""
            if (code != "00") {
                return ApiPage(false, emptyList(), 0, "resultCode=$code $msg")
            }
            val bodyObj = response?.optJSONObject("body")
            val totalCount = bodyObj?.optInt("totalCount", 0) ?: 0
            val itemsNode = bodyObj?.opt("items")
            val arr: JSONArray? = when (itemsNode) {
                is JSONArray -> itemsNode
                is JSONObject -> itemsNode.optJSONArray("item")
                else -> null
            }
            val items = ArrayList<SpeedCamera>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    parseSpeedCamera(o)?.let { items.add(it) }
                }
            }
            ApiPage(true, items, totalCount, "OK")
        } catch (e: Exception) {
            ApiPage(false, emptyList(), 0, e.message ?: e.javaClass.simpleName)
        }
    }

    /** 오픈API 항목(JSON) → [SpeedCamera]. 내장 DB 와 같은 기준으로 비주행 단속은 null 로 제외한다. */
    internal fun parseSpeedCamera(o: JSONObject): SpeedCamera? {
        val lat = o.optString("latitude", "").toDoubleOrNull() ?: return null
        val lng = o.optString("longitude", "").toDoubleOrNull() ?: return null
        if (lat !in 33.0..39.5 || lng !in 124.0..132.5) return null
        val mask0 = KoreaSpeedCameraDb.typeMaskFromRegltSe(o.optString("regltSe", ""))
        if (mask0 == 0) return null
        val pos = KoreaSpeedCameraDb.sectionPosFromCode(o.optString("regltSctnLcSe", ""))
        var mask = mask0
        if (pos != SpeedCamera.SECTION_NONE) mask = mask or SpeedCamera.TYPE_SECTION
        val limit = o.optString("lmttVe", "").toDoubleOrNull()?.toInt()?.coerceIn(0, 160) ?: 0
        val sectionLen = KoreaSpeedCameraDb.sectionLengthMeters(o.optString("ovrspdRegltSctnLt", ""))
        val drc = KoreaSpeedCameraDb.normalizeFieldCode(o.optString("roadRouteDrc", "")).toIntOrNull() ?: 0
        val prt = KoreaSpeedCameraDb.normalizeFieldCode(o.optString("prtcareaType", "")).toIntOrNull() ?: 0
        return SpeedCamera(
            lat = lat, lng = lng, maxspeedKmh = limit,
            typeMask = mask, sectionPos = pos, sectionLenM = sectionLen,
            directionCode = if (drc in 0..3) drc else 0,
            protectedZone = when (prt) {
                1 -> SpeedCamera.PROTECTED_CHILD
                2 -> SpeedCamera.PROTECTED_ELDERLY
                else -> SpeedCamera.PROTECTED_NONE
            },
            roadNameHash = KoreaSpeedCameraDb.roadNameHash(o.optString("roadRouteNm", ""))
        )
    }

    private fun isUnmetered(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } catch (_: Exception) {
            false
        }
    }

    private fun get(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("User-Agent", "BalniHudMaps/2.15")
            setRequestProperty("Accept", "application/json")
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.readText() ?: ""
            if (code !in 200..299) throw RuntimeException("HTTP $code: ${text.take(160)}")
            text
        } finally {
            conn.disconnect()
        }
    }
}
