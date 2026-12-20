package com.rokid.hud.phone

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v5.2 (#18): **익명 도로 제보 자동 수집** — 테슬라 스타일 피드백 파이프라인의 앱 쪽 순수 로직.
 *
 *  - 앱에는 **GitHub 토큰·가짜 Worker URL 을 절대 넣지 않는다**. 사용자가 직접 배포한
 *    Cloudflare Worker 중계 URL(`https://…workers.dev`)을 넣고 공유를 켰을 때만 HTTPS POST 로 보낸다.
 *  - [RoadReportPrivacyFilter] 가 집·회사 저장 좌표 반경 300m 안의 제보를 **자동 제외**하고
 *    좌표를 소수 4자리(약 11m)로 반올림하며 이름·전화·이메일·기기 ID 같은 개인정보 문구를 지운다.
 *  - [RoadReportQueue] 는 오프라인/실패 시 로컬 큐에 보관하고(중복 제거·용량 상한) 나중에 재시도한다.
 *  - [RoadReportIssueFormatter] 는 Worker 가 GitHub Issue 로 적재할 표준 포맷(라벨 `road-report`,
 *    `region:*`, `type:*`)을 만든다 — 추후 펌업 때 `gh issue list --label road-report` 로
 *    지역별 요약을 보고 `전체 반영 / 부분 반영 / 특정 항목만 반영` 을 고를 수 있다.
 *
 * 안드로이드에 의존하지 않는 부분은 JVM 단위 테스트(`V52RoadReportTest`, `V52E2ESimulationTest`)로 검증한다.
 */

/** 익명 도로 제보 한 건 — 개인정보 필드는 처음부터 담지 않는다(도로 위치·분류·수정값·버전·시각만). */
data class RoadReport(
    val id: String,
    /** `speed_limit` | `mobile_camera` | `fixed_camera` | `lane` | `school_zone` | `elderly_zone` |
     *  `construction` | `accident` | `congestion` | `hazard` | `closure` */
    val category: String,
    /** 수정값 — 예: 제한속도 `50`, 차선 `S,S,S`, 등록/해제 `add`/`remove` */
    val value: String,
    val lat: Double,
    val lng: Double,
    val roadName: String = "",
    val appVersion: String = "",
    val createdAtMs: Long = 0L,
    /** v5.8 (9): 진행 방향(8방위 `N`·`NE`·`E`·`SE`·`S`·`SW`·`W`·`NW`) — 개인 식별정보 아님(도로 진행 방향만). */
    val direction: String = ""
)

object RoadReportPrivacyFilter {

    /** 집·회사 주변 제외 반경(m) — 이 안의 제보는 중계로 보내지 않는다(로컬 교정만 유지). */
    const val EXCLUDE_RADIUS_M = 300.0

    /** 전송 좌표 소수 자리 — 4자리(위도 약 11m). */
    const val COORD_DECIMALS = 4

    /** 중계로 보낼 수 있는 도로 제보 분류 화이트리스트. */
    val ALLOWED_CATEGORIES: Set<String> = setOf(
        "speed_limit", "mobile_camera", "fixed_camera", "lane",
        "school_zone", "elderly_zone", "construction", "accident",
        "congestion", "hazard", "closure"
    )

    private val EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val PHONE = Regex("""(?:\+?\d{1,3}[\s\-]?)?(?:0\d{1,2})[\s\-]?\d{3,4}[\s\-]?\d{4}""")
    private val LONG_ID = Regex("""\b[A-Fa-f0-9]{16,}\b""")
    private val NAME_LIKE = Regex("""(?:이름|성명|전화|연락처|계정|아이디|기기\s*ID)\s*[:：]?\s*\S+""")

    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        return r * 2 * asin(sqrt(a))
    }

    /** 저장된 집·회사 좌표 반경 [radiusM] 안이면 true — 익명 전송 제외 대상. */
    fun isExcludedZone(
        lat: Double,
        lng: Double,
        homeWork: List<Pair<Double, Double>>,
        radiusM: Double = EXCLUDE_RADIUS_M
    ): Boolean {
        if (lat == 0.0 && lng == 0.0) return true
        return homeWork.any { (hLat, hLng) ->
            (hLat != 0.0 || hLng != 0.0) && distanceM(lat, lng, hLat, hLng) <= radiusM
        }
    }

    /** 좌표를 소수 [COORD_DECIMALS] 자리로 반올림(도로 위치 수준만 남긴다). */
    fun roundCoord(v: Double): Double {
        val f = 10.0.pow(COORD_DECIMALS)
        return round(v * f) / f
    }

    /** v5.8 (9): 진행 방위(도, 0=북) → 8방위 키(`N`·`NE`·`E`·`SE`·`S`·`SW`·`W`·`NW`). 모르면 빈 문자열. */
    fun compassDirection(headingDeg: Float): String {
        if (!headingDeg.isFinite() || headingDeg < 0f) return ""
        val keys = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((headingDeg % 360f + 360f) % 360f) / 45f + 0.5f).toInt() % 8
        return keys[idx]
    }

    /** 방향 키를 정규화한다 — 허용된 8방위만 남기고 아니면 빈 문자열. */
    fun normalizeDirection(raw: String): String {
        val t = raw.trim().uppercase()
        return if (t in setOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")) t else ""
    }

    /** 자유 문구에서 이메일·전화번호·긴 기기 ID·이름 표기를 지운다. 남는 게 없으면 빈 문자열. */
    fun redactPersonalInfo(text: String): String {
        if (text.isBlank()) return ""
        var s = text
        s = EMAIL.replace(s, " ")
        s = NAME_LIKE.replace(s, " ")
        s = PHONE.replace(s, " ")
        s = LONG_ID.replace(s, " ")
        return s.replace(Regex("""\s+"""), " ").trim().take(120)
    }

    /**
     * 제보를 익명 전송 가능한 형태로 정리한다.
     *  - 분류 화이트리스트 밖 → null
     *  - 집·회사 반경 300m 안 → null(로컬 교정만 유지)
     *  - 좌표는 소수 4자리로 반올림, 도로명·수정값의 개인정보 문구 제거
     */
    fun sanitize(
        report: RoadReport,
        homeWork: List<Pair<Double, Double>>,
        radiusM: Double = EXCLUDE_RADIUS_M
    ): RoadReport? {
        val category = report.category.trim().lowercase()
        if (category !in ALLOWED_CATEGORIES) return null
        if (report.lat.isNaN() || report.lng.isNaN()) return null
        if (report.lat == 0.0 && report.lng == 0.0) return null
        if (isExcludedZone(report.lat, report.lng, homeWork, radiusM)) return null
        // 개인정보 문구를 지운 뒤 빈 값이 되면 원문을 되살리지 않고 안전한 기본값으로 둔다(유출 방지)
        val redacted = redactPersonalInfo(report.value)
        val value = when {
            redacted.isNotBlank() -> redacted
            report.value.isBlank() -> ""
            else -> "reported"
        }
        return report.copy(
            category = category,
            value = value,
            lat = roundCoord(report.lat),
            lng = roundCoord(report.lng),
            roadName = redactPersonalInfo(report.roadName),
            direction = normalizeDirection(report.direction),
            id = report.id.ifBlank { fingerprint(category, value, report.lat, report.lng) }
        )
    }

    /** 중복 제거용 지문 — 분류·값·약 25m 격자. */
    fun fingerprint(category: String, value: String, lat: Double, lng: Double): String {
        val gLat = round(lat * 4000.0) / 4000.0 // ≈ 28m
        val gLng = round(lng * 4000.0) / 4000.0
        return String.format(Locale.US, "%s|%s|%.4f|%.4f", category, value.trim().lowercase(), gLat, gLng)
    }
}

/** 큐 영속화 저장소 추상화 — 실제 앱은 SharedPreferences, 테스트는 메모리 저장소. */
interface RoadReportStore {
    fun load(): String?
    fun save(value: String)
}

class SharedPrefsRoadReportStore(private val prefs: android.content.SharedPreferences) : RoadReportStore {
    override fun load(): String? = prefs.getString("queue_v1", null)
    override fun save(value: String) { prefs.edit().putString("queue_v1", value).apply() }
}

class MemoryRoadReportStore(var value: String? = null) : RoadReportStore {
    override fun load(): String? = value
    override fun save(value: String) { this.value = value }
}

/**
 * 오프라인 큐 — 실패·오프라인 제보를 보관하고 중복을 제거하며 용량 상한([maxItems])을 지킨다.
 * 형식: 한 줄에 한 건, 필드는 URL 인코딩(순수 Kotlin 으로 직렬화해 JVM 테스트가 쉽다).
 */
class RoadReportQueue(
    private val store: RoadReportStore,
    val maxItems: Int = 200
) {
    companion object {
        private const val SEP = "|"
        private const val FIELD_SEP = "\t"
        /** 같은 지문은 이 시간 안에 다시 넣지 않는다(중복 방지). */
        const val DEDUPE_WINDOW_MS = 6 * 60 * 60 * 1000L
    }

    private var uploadedFingerprints: MutableMap<String, Long> = HashMap()

    fun pending(): List<RoadReport> {
        val raw = store.load()?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<RoadReport>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val parts = line.split(SEP)
            if (parts.size < 8) continue
            try {
                out.add(
                    RoadReport(
                        id = dec(parts[0]),
                        category = dec(parts[1]),
                        value = dec(parts[2]),
                        lat = parts[3].toDouble(),
                        lng = parts[4].toDouble(),
                        roadName = dec(parts[5]),
                        appVersion = dec(parts[6]),
                        createdAtMs = parts[7].toLongOrNull() ?: 0L,
                        direction = if (parts.size >= 9) dec(parts[8]) else ""
                    )
                )
            } catch (_: Exception) {
            }
        }
        return out
    }

    private fun persist(list: List<RoadReport>) {
        store.save(list.joinToString("\n") { r ->
            listOf(enc(r.id), enc(r.category), enc(r.value), r.lat.toString(), r.lng.toString(),
                enc(r.roadName), enc(r.appVersion), r.createdAtMs.toString(), enc(r.direction)).joinToString(SEP)
        })
    }

    /**
     * 제보를 큐에 넣는다.
     *  - 같은 지문(분류·값·≈28m 격자)이 이미 큐에 있거나 최근에 올라간 기록이면 false(중복)
     *  - 상한([maxItems])을 넘으면 가장 오래된 것부터 버린다.
     */
    fun enqueue(report: RoadReport, nowMs: Long = System.currentTimeMillis()): Boolean {
        val fp = RoadReportPrivacyFilter.fingerprint(report.category, report.value, report.lat, report.lng)
        val list = pending().toMutableList()
        val dup = list.any {
            RoadReportPrivacyFilter.fingerprint(it.category, it.value, it.lat, it.lng) == fp
        }
        if (dup) return false
        val lastUpload = uploadedFingerprints[fp]
        if (lastUpload != null && nowMs - lastUpload < DEDUPE_WINDOW_MS) return false
        list.add(report)
        val trimmed = if (list.size > maxItems) list.takeLast(maxItems) else list
        persist(trimmed)
        return true
    }

    fun remove(id: String) {
        val list = pending().filter { it.id != id }
        persist(list)
    }

    fun recordUploaded(report: RoadReport, nowMs: Long = System.currentTimeMillis()) {
        uploadedFingerprints[RoadReportPrivacyFilter.fingerprint(report.category, report.value, report.lat, report.lng)] = nowMs
    }

    fun size(): Int = pending().size

    fun clear() {
        store.save("")
        uploadedFingerprints.clear()
    }

    private fun enc(s: String): String = try { URLEncoder.encode(s, "UTF-8") } catch (_: Exception) { s }
    private fun dec(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }
}

/** 중계 서버 전송 추상화 — 실제 앱은 HTTPS, 테스트는 가짜 전송. */
fun interface RoadReportTransport {
    /** @return HTTP 상태 코드(성공 200~299), 실패는 -1. */
    fun post(url: String, jsonBody: String): Int
}

data class RoadReportUploadResult(
    val attempted: Int = 0,
    val succeeded: Int = 0,
    val failed: Int = 0,
    /** 전송하지 않은 이유 — `share_off` | `no_relay` | `insecure_url` | 빈 문자열 */
    val skippedReason: String = ""
) {
    val ok: Boolean get() = skippedReason.isEmpty()
}

/**
 * 중계 업로더 — 공유 ON + HTTPS 중계 URL 이 있을 때만 큐의 제보를 보낸다.
 * 실패한 제보는 큐에 남아 다음 기회에 자동 재시도된다.
 */
class RoadReportUploader(
    private val queue: RoadReportQueue,
    private val transport: RoadReportTransport,
    private val maxBatch: Int = 10
) {
    companion object {
        /** https URL 만 허용한다(평문 http·빈 값 거부). */
        fun isAllowedRelayUrl(url: String): Boolean {
            val u = url.trim().lowercase()
            return u.startsWith("https://") && u.length > "https://".length + 3 && !u.contains(" ")
        }
    }

    fun uploadPending(shareEnabled: Boolean, relayUrl: String): RoadReportUploadResult {
        if (!shareEnabled) return RoadReportUploadResult(skippedReason = "share_off")
        val url = relayUrl.trim()
        if (url.isEmpty()) return RoadReportUploadResult(skippedReason = "no_relay")
        if (!isAllowedRelayUrl(url)) return RoadReportUploadResult(skippedReason = "insecure_url")
        val items = queue.pending().take(maxBatch)
        if (items.isEmpty()) return RoadReportUploadResult()
        var ok = 0
        var fail = 0
        for (r in items) {
            val code = try { transport.post(url, RoadReportIssueFormatter.toJson(r)) } catch (_: Exception) { -1 }
            if (code in 200..299) {
                queue.remove(r.id)
                queue.recordUploaded(r)
                ok++
            } else {
                fail++
            }
        }
        return RoadReportUploadResult(attempted = items.size, succeeded = ok, failed = fail)
    }
}

/** 실제 HTTPS 전송(Android) — OkHttp 대신 HttpURLConnection(의존성 최소). */
class HttpsRoadReportTransport : RoadReportTransport {
    override fun post(url: String, jsonBody: String): Int {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "BalniHudMaps")
                setRequestProperty("Accept-Encoding", "identity")
            }
            try {
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
                conn.responseCode
            } finally {
                try { conn.disconnect() } catch (_: Exception) {}
            }
        } catch (_: Exception) {
            -1
        }
    }
}

/**
 * GitHub Issue 표준 포맷터 — Worker(`workers/road-report-relay`)가 그대로 Issues API 로 적재한다.
 * 라벨: `road-report`, `region:<지역키>`, `type:<분류>`.
 */
object RoadReportIssueFormatter {

    data class IssueDraft(val title: String, val body: String, val labels: List<String>)

    fun regionKey(lat: Double, lng: Double): String = when {
        lat in 37.40..37.72 && lng in 126.73..127.22 -> "seoul"
        lat in 37.25..37.75 && lng in 126.35..126.95 -> "incheon"
        lat in 36.80..38.30 && lng in 126.35..127.90 -> "gyeonggi"
        lat in 35.00..35.40 && lng in 128.90..129.30 -> "busan"
        lat in 35.70..36.10 && lng in 128.40..128.80 -> "daegu"
        lat in 36.20..36.50 && lng in 127.20..127.60 -> "daejeon"
        lat in 35.00..35.30 && lng in 126.70..127.00 -> "gwangju"
        lat in 33.10..33.60 && lng in 126.10..126.95 -> "jeju"
        else -> "kr"
    }

    fun regionName(lat: Double, lng: Double): String = when (regionKey(lat, lng)) {
        "seoul" -> "서울특별시"
        "incheon" -> "인천광역시"
        "gyeonggi" -> "경기도"
        "busan" -> "부산광역시"
        "daegu" -> "대구광역시"
        "daejeon" -> "대전광역시"
        "gwangju" -> "광주광역시"
        "jeju" -> "제주특별자치도"
        else -> "대한민국"
    }

    fun categoryLabel(category: String): String = when (category) {
        "speed_limit" -> "제한속도"
        "mobile_camera" -> "이동식 단속 카메라"
        "fixed_camera" -> "고정 단속 카메라"
        "lane" -> "차선·회전 안내"
        "school_zone" -> "어린이보호구역"
        "elderly_zone" -> "노인보호구역"
        "construction" -> "공사중"
        "accident" -> "사고"
        "congestion" -> "정체"
        "hazard" -> "위험물"
        "closure" -> "차단"
        else -> category
    }

    fun labels(report: RoadReport): List<String> = listOf(
        "road-report",
        "region:${regionKey(report.lat, report.lng)}",
        "type:${report.category}"
    )

    fun title(report: RoadReport): String {
        val road = report.roadName.ifBlank { String.format(Locale.US, "%.4f, %.4f", report.lat, report.lng) }
        return "[도로제보] ${regionName(report.lat, report.lng)} · $road · ${categoryLabel(report.category)}"
    }

    fun format(report: RoadReport): IssueDraft {
        val body = buildString {
            appendLine("## 익명 도로 제보 (Balni 내비 v5.2)")
            appendLine()
            appendLine("- 지역: ${regionName(report.lat, report.lng)} (`${regionKey(report.lat, report.lng)}`)")
            appendLine("- 분류: ${categoryLabel(report.category)} (`${report.category}`)")
            appendLine("- 수정값: `${report.value}`")
            appendLine("- 도로 위치: `${String.format(Locale.US, "%.4f", report.lat)}, ${String.format(Locale.US, "%.4f", report.lng)}`")
            if (report.roadName.isNotBlank()) appendLine("- 도로명: ${report.roadName}")
            if (report.direction.isNotBlank()) appendLine("- 방향: ${report.direction}")
            appendLine("- 앱 버전: ${report.appVersion.ifBlank { "unknown" }}")
            appendLine("- 시각(UTC ms): ${report.createdAtMs}")
            appendLine()
            appendLine("> 개인정보 없음 — 집·회사 300m 제외, 이름·계정·기기 ID 미전송.")
            appendLine("> 펌업 시 `gh issue list --label road-report` 로 지역별 검토 후 반영 범위를 고릅니다.")
        }
        return IssueDraft(title = title(report), body = body, labels = labels(report))
    }

    fun esc(s: String): String = buildString {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c < ' ') append(" ") else append(c)
        }
    }

    /** 중계 Worker 로 보내는 JSON — 개인정보 필드 없음. */
    fun toJson(report: RoadReport): String {
        val draft = format(report)
        return buildString {
            append("{")
            append("\"category\":\"").append(esc(report.category)).append("\",")
            append("\"value\":\"").append(esc(report.value)).append("\",")
            append("\"lat\":").append(String.format(Locale.US, "%.4f", report.lat)).append(",")
            append("\"lng\":").append(String.format(Locale.US, "%.4f", report.lng)).append(",")
            append("\"region\":\"").append(esc(regionKey(report.lat, report.lng))).append("\",")
            append("\"regionName\":\"").append(esc(regionName(report.lat, report.lng))).append("\",")
            append("\"roadName\":\"").append(esc(report.roadName)).append("\",")
            if (report.direction.isNotBlank()) append("\"direction\":\"").append(esc(report.direction)).append("\",")
            append("\"appVersion\":\"").append(esc(report.appVersion)).append("\",")
            append("\"createdAtMs\":").append(report.createdAtMs).append(",")
            append("\"issue\":{")
            append("\"title\":\"").append(esc(draft.title)).append("\",")
            append("\"body\":\"").append(esc(draft.body)).append("\",")
            append("\"labels\":[").append(draft.labels.joinToString(",") { "\"${esc(it)}\"" }).append("]")
            append("}")
            append("}")
        }
    }
}

/**
 * 폰 앱 설정 — 익명 도로 제보 공유 ON/OFF 와 중계 URL.
 * 기본 OFF, URL 기본 공란(가짜 URL 없음).
 */
object RoadReportSettings {
    const val CONSENT_TEXT =
        "속도·카메라·차선 등 도로 제보만 익명으로 전송됩니다. 집·회사 주변(300m)과 이름·계정·기기 ID는 보내지 않습니다."

    private const val PREFS = "balni_road_report_prefs"
    private const val KEY_SHARE = "share_enabled"
    private const val KEY_URL = "relay_url"
    private const val KEY_LAST_STATUS = "last_upload_status"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isShareEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHARE, false)

    fun setShareEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_SHARE, on).apply()
    }

    /**
     * 중계 서버 URL — 사용자가 저장한 값이 우선, 없으면 빌드에 심어진 공용 기본값([BuildConfig.ROAD_REPORT_RELAY_URL],
     * 비어 있으면 미설정). 저장소에는 URL·토큰을 하드코딩하지 않는다.
     */
    fun relayUrl(ctx: Context): String {
        val saved = prefs(ctx).getString(KEY_URL, "").orEmpty().trim()
        if (saved.isNotEmpty()) return saved
        return try { BuildConfig.ROAD_REPORT_RELAY_URL.trim() } catch (_: Exception) { "" }
    }

    fun setRelayUrl(ctx: Context, url: String) {
        prefs(ctx).edit().putString(KEY_URL, url.trim()).apply()
    }

    @Volatile private var queueCache: RoadReportQueue? = null

    fun queue(ctx: Context): RoadReportQueue {
        queueCache?.let { return it }
        synchronized(this) {
            queueCache?.let { return it }
            val q = RoadReportQueue(SharedPrefsRoadReportStore(prefs(ctx)))
            queueCache = q
            return q
        }
    }

    fun resetForTests() { queueCache = null }

    /** 집·회사 저장 좌표 목록(반경 300m 제외용) — 개인 주소는 코드에 하드코딩하지 않는다. */
    fun homeWorkCoords(ctx: Context): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        for (slot in listOf(HomeWorkSlot.HOME, HomeWorkSlot.WORK)) {
            try {
                val p = HomeWorkPlaces.load(ctx, slot)
                if (p != null) out.add(p.lat to p.lng)
            } catch (_: Exception) {
            }
        }
        return out
    }

    /**
     * 제보를 프라이버시 필터로 거른 뒤 익명 큐에 넣는다.
     * @return 큐에 새로 들어갔으면 true(제외·중복이면 false).
     */
    fun submit(ctx: Context, category: String, value: String, lat: Double, lng: Double, roadName: String = "",
               appVersion: String = "", nowMs: Long = System.currentTimeMillis(),
               direction: String = ""): Boolean {
        if (lat == 0.0 && lng == 0.0) return false
        val report = RoadReport(
            id = RoadReportPrivacyFilter.fingerprint(category, value, lat, lng),
            category = category, value = value, lat = lat, lng = lng,
            roadName = roadName, appVersion = appVersion, createdAtMs = nowMs,
            direction = RoadReportPrivacyFilter.normalizeDirection(direction)
        )
        val safe = RoadReportPrivacyFilter.sanitize(report, homeWorkCoords(ctx)) ?: return false
        return queue(ctx).enqueue(safe, nowMs)
    }

    /** 마지막 중계 전송 결과를 저장한다(정직한 상태 표출용). */
    fun recordUploadStatus(ctx: Context, text: String) {
        prefs(ctx).edit().putString(KEY_LAST_STATUS, text).apply()
    }

    fun lastUploadStatus(ctx: Context): String = prefs(ctx).getString(KEY_LAST_STATUS, "").orEmpty()

    /**
     * v5.8 (9): 지금 제보 큐·중계 상태를 **솔직하게** 한 줄로 — 설정 화면·확인 음성에 그대로 쓴다.
     *  - 공유 OFF: 이 기기에만 저장(서버로 보내지 않음)
     *  - 공유 ON + URL 미설정: 로컬 큐에 보관(중계 배포·URL 설정 후 자동 전송)
     *  - 공유 ON + URL 있음: 전송 대기 N건 · 마지막 전송 결과
     */
    fun statusSummary(ctx: Context): String {
        val q = queue(ctx).size()
        val on = isShareEnabled(ctx)
        val url = relayUrl(ctx)
        return when {
            !on -> "익명 공유 OFF — 이 기기에만 저장(로컬 대기 ${q}건)"
            url.isBlank() -> "중계 서버 미설정 — 로컬 큐 ${q}건 보관(설정되면 자동 전송)"
            else -> {
                val last = lastUploadStatus(ctx)
                val base = if (q > 0) "중계 전송 대기 ${q}건" else "중계 전송 대기 0건"
                if (last.isBlank()) base else "$base · $last"
            }
        }
    }

    /** 설정이 켜져 있으면 백그라운드로 큐를 중계 서버에 올린다. */
    fun flushAsync(ctx: Context, executor: java.util.concurrent.Executor) {
        val app = ctx.applicationContext ?: ctx
        if (!isShareEnabled(app)) return
        val url = relayUrl(app)
        if (url.isBlank()) return
        executor.execute {
            try {
                val uploader = RoadReportUploader(queue(app), HttpsRoadReportTransport())
                val res = uploader.uploadPending(shareEnabled = true, relayUrl = url)
                val whenText = java.text.SimpleDateFormat("MM-dd HH:mm", Locale.KOREA).format(java.util.Date())
                val status = when {
                    res.attempted == 0 -> "마지막 전송 시도 $whenText · 보낼 제보 없음"
                    res.failed == 0 -> "마지막 전송 $whenText · 성공 ${res.succeeded}건"
                    res.succeeded == 0 -> "마지막 전송 $whenText · 실패 ${res.failed}건(큐 유지)"
                    else -> "마지막 전송 $whenText · 성공 ${res.succeeded}건/실패 ${res.failed}건(큐 유지)"
                }
                recordUploadStatus(app, status)
            } catch (_: Exception) {
            }
        }
    }
}
