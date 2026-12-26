package com.rokid.hud.phone

import android.content.Context
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * v5.2 (#13): **안경 원터치 음성 교정·제보 — 전 카테고리 로컬 DB**.
 *
 * 사용자가 안경테를 한 번 터치하고 말한 도로 안내 항목(제한속도·이동식/고정 단속 카메라·차선 방향·
 * 어린이보호구역·노인보호구역·공사중·사고·정체·위험물·차단 …)을 **그 좌표·교차로 기준으로 로컬 저장**해
 * 현재 안내에 즉시 반영하고, 재방문 시에도 자동으로 다시 적용한다.
 *
 * - `construction`(공사중)은 안경 HUD 에 **공사 그림 아이콘**(단색 `#00FF66` Canvas 벡터)으로 표출된다.
 * - 알림은 반경 [RoadAlert.radiusM] 안에서 유효하며 [DEFAULT_TTL_MS] 뒤 자동 만료된다.
 * - 안드로이드에 의존하지 않는 부분은 JVM 단위 테스트로 검증한다(`V52VoiceReportTest`, `V52E2ESimulationTest`).
 */
data class RoadAlert(
    val id: String,
    /** `construction` | `accident` | `congestion` | `hazard` | `closure` | `elderly_zone` | `school_zone` | `fixed_camera` */
    val kind: String,
    val text: String = "",
    val lat: Double,
    val lng: Double,
    val radiusM: Double = RoadAlertStore.DEFAULT_RADIUS_M,
    val createdAtMs: Long = 0L,
    val expiresAtMs: Long = 0L
)

/** 알림 저장소 추상화(테스트=메모리, 앱=SharedPreferences). */
interface RoadAlertStorage {
    fun load(): String?
    fun save(value: String)
}

class SharedPrefsRoadAlertStorage(private val prefs: android.content.SharedPreferences) : RoadAlertStorage {
    override fun load(): String? = prefs.getString("road_alerts_v1", null)
    override fun save(value: String) { prefs.edit().putString("road_alerts_v1", value).apply() }
}

class MemoryRoadAlertStorage(var value: String? = null) : RoadAlertStorage {
    override fun load(): String? = value
    override fun save(value: String) { this.value = value }
}

class RoadAlertStore(
    private val storage: RoadAlertStorage,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val DEFAULT_RADIUS_M = 150.0
        const val DEDUPE_RADIUS_M = 40.0
        const val REMOVE_RADIUS_M = 120.0
        const val DEFAULT_TTL_MS = 30L * 24 * 60 * 60 * 1000
        const val MAX_ALERTS = 200
        const val SEP = "|"

        /** v0.82 (#1): 단속카메라 종류 — 상단 글자 칩은 막고 하단 카메라 그림 칩으로만 띄운다 */
        val CAMERA_KINDS = setOf("fixed_camera", "mobile_camera", "signal_camera", "signal_speed_camera")

        /** 음성 명령 별칭 → 표준 종류 키. */
        fun normalizeKind(raw: String?): String {
            val k = raw?.trim()?.lowercase().orEmpty()
            return when {
                k.isEmpty() -> ""
                k.contains("construction") || k.contains("공사") || k.contains("roadwork") -> "construction"
                k.contains("elderly") || k.contains("노인") || k.contains("실버") -> "elderly_zone"
                k.contains("school") || k.contains("어린이") || k.contains("스쿨") -> "school_zone"
                k.contains("fixed") && k.contains("cam") -> "fixed_camera"
                k.contains("mobile") && k.contains("cam") -> "mobile_camera"
                // v0.80 (VOICE-SIGNAL-CAM-CRUD-01): 신호 단속 카메라 — 신호·과속 동시 / 신호위반
                k.contains("signal") && k.contains("speed") -> "signal_speed_camera"
                k.contains("signal") -> "signal_camera"
                k.contains("accident") || k.contains("사고") -> "accident"
                k.contains("congestion") || k.contains("정체") || k.contains("막힘") -> "congestion"
                k.contains("hazard") || k.contains("위험물") || k.contains("장애물") || k.contains("낙하") -> "hazard"
                k.contains("closure") || k.contains("차단") || k.contains("통제") || k.contains("폐쇄") -> "closure"
                else -> ""
            }
        }

        fun kindLabel(kind: String): String = when (kind) {
            "construction" -> "공사중"
            "accident" -> "사고"
            "congestion" -> "정체"
            "hazard" -> "위험물"
            "closure" -> "차단"
            "elderly_zone" -> "노인보호구역"
            "school_zone" -> "어린이보호구역"
            "fixed_camera" -> "고정 단속 카메라"
            "mobile_camera" -> "이동식 단속 카메라"
            "signal_camera" -> "신호위반 단속카메라"
            "signal_speed_camera" -> "신호·과속 동시단속카메라"
            else -> kind
        }
    }

    private fun enc(s: String): String = try { URLEncoder.encode(s, "UTF-8") } catch (_: Exception) { s }
    private fun dec(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }

    fun all(): List<RoadAlert> {
        val raw = storage.load()?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        val out = ArrayList<RoadAlert>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val p = line.split(SEP)
            if (p.size < 8) continue
            try {
                out.add(
                    RoadAlert(
                        id = dec(p[0]), kind = dec(p[1]), text = dec(p[2]),
                        lat = p[3].toDouble(), lng = p[4].toDouble(),
                        radiusM = p[5].toDoubleOrNull() ?: DEFAULT_RADIUS_M,
                        createdAtMs = p[6].toLongOrNull() ?: 0L,
                        expiresAtMs = p[7].toLongOrNull() ?: 0L
                    )
                )
            } catch (_: Exception) {
            }
        }
        return out
    }

    private fun persist(list: List<RoadAlert>) {
        storage.save(list.joinToString("\n") { a ->
            listOf(enc(a.id), enc(a.kind), enc(a.text), a.lat.toString(), a.lng.toString(),
                a.radiusM.toString(), a.createdAtMs.toString(), a.expiresAtMs.toString()).joinToString(SEP)
        })
    }

    /** 만료된 항목을 정리한 목록. */
    fun active(nowMs: Long = clock()): List<RoadAlert> = all().filter { it.expiresAtMs <= 0L || it.expiresAtMs > nowMs }

    /**
     * 알림 등록/수정 — 같은 종류가 40m 안에 있으면 새 값으로 덮어쓴다(수정).
     * @return 저장된 알림(좌표가 (0,0)이거나 종류를 모르면 null)
     */
    fun add(
        kind: String,
        lat: Double,
        lng: Double,
        text: String = "",
        radiusM: Double = DEFAULT_RADIUS_M,
        ttlMs: Long = DEFAULT_TTL_MS,
        nowMs: Long = clock()
    ): RoadAlert? {
        val k = normalizeKind(kind)
        if (k.isEmpty()) return null
        if (lat == 0.0 && lng == 0.0) return null
        val list = all().toMutableList()
        list.removeAll {
            it.kind == k && RoadReportPrivacyFilter.distanceM(lat, lng, it.lat, it.lng) <= DEDUPE_RADIUS_M &&
                (it.expiresAtMs <= 0L || it.expiresAtMs > nowMs)
        }
        val item = RoadAlert(
            id = "${k}_${String.format(Locale.US, "%.4f_%.4f", lat, lng)}",
            kind = k, text = text.trim(), lat = lat, lng = lng,
            radiusM = radiusM.coerceIn(30.0, 1000.0),
            createdAtMs = nowMs,
            expiresAtMs = if (ttlMs > 0) nowMs + ttlMs else 0L
        )
        list.add(item)
        persist(list.sortedByDescending { it.createdAtMs }.take(MAX_ALERTS))
        return item
    }

    /**
     * 해제 — 120m 안 같은 종류(종류가 비면 모든 종류) 알림을 지운다.
     * @return 지운 개수
     */
    fun removeNear(kind: String, lat: Double, lng: Double, radiusM: Double = REMOVE_RADIUS_M): Int {
        if (lat == 0.0 && lng == 0.0) return 0
        val k = normalizeKind(kind)
        val list = all().toMutableList()
        val before = list.size
        list.removeAll {
            (k.isEmpty() || it.kind == k) &&
                RoadReportPrivacyFilter.distanceM(lat, lng, it.lat, it.lng) <= radiusM
        }
        if (list.size == before) return 0
        persist(list)
        return before - list.size
    }

    /**
     * 지금 위치에서 전방/현재로 표시할 알림 — 반경 안에서 가장 가까운 알림 하나와 남은 거리(m).
     * 우선순위: 공사중 > 차단/위험물 > 사고 > 보호구역 > 정체.
     * v0.82 (#6 ROUTE-DIRECTION-GUARD-ALL-01): [headingDeg] 를 주면 진행 방향 **뒤쪽(±90° 밖)** 알림은 지나간 것으로 보고
     * 빼어 지나간 공사중·보호구역·카메라가 칩에 남지 않게 한다. 모르면(null) 기존 그대로.
     */
    fun ahead(lat: Double, lng: Double, nowMs: Long = clock(), headingDeg: Float? = null): Pair<RoadAlert, Int>? {
        if (lat == 0.0 && lng == 0.0) return null
        val candidates = active(nowMs).mapNotNull { a ->
            val d = RoadReportPrivacyFilter.distanceM(lat, lng, a.lat, a.lng)
            if (d <= a.radiusM + 150.0) Pair(a, d) else null
        }.filter { (a, d) ->
            headingDeg == null || !headingDeg.isFinite() || d < 1.0 ||
                com.rokid.hud.shared.guide.RouteDirectionGuardPolicy.isAheadOfTravel(lat, lng, headingDeg.toDouble(), a.lat, a.lng)
        }
        if (candidates.isEmpty()) return null
        val sorted = candidates.sortedWith(
            compareBy<Pair<RoadAlert, Double>>({ priority(it.first.kind) }, { it.second })
        )
        val best = sorted.first()
        return Pair(best.first, best.second.toInt())
    }

    /**
     * v0.82 (#1): 진행 방향 앞쪽 **단속카메라 알림** 중 가장 가까운 하나 — `ahead` 의 우선순위(공사중 우선)에 가려지지 않게
     * 카메라 종류만 따로 조회해 하단 카메라 그림 칩으로 승계한다(모의주행 포함).
     */
    fun nearestCameraAhead(lat: Double, lng: Double, headingDeg: Float?, nowMs: Long = clock()): Pair<RoadAlert, Int>? {
        if (lat == 0.0 && lng == 0.0) return null
        var best: Pair<RoadAlert, Int>? = null
        var bestD = Double.MAX_VALUE
        for (a in active(nowMs)) {
            if (a.kind !in CAMERA_KINDS) continue
            val d = RoadReportPrivacyFilter.distanceM(lat, lng, a.lat, a.lng)
            if (d > a.radiusM + 150.0) continue
            if (headingDeg != null && headingDeg.isFinite() && d >= 1.0 &&
                !com.rokid.hud.shared.guide.RouteDirectionGuardPolicy.isAheadOfTravel(lat, lng, headingDeg.toDouble(), a.lat, a.lng)
            ) continue
            if (d < bestD) {
                bestD = d
                best = Pair(a, d.toInt())
            }
        }
        return best
    }

    private fun priority(kind: String): Int = when (kind) {
        "construction" -> 0
        "closure", "hazard" -> 1
        "accident" -> 2
        "elderly_zone", "school_zone" -> 3
        "fixed_camera", "mobile_camera" -> 4
        "signal_camera", "signal_speed_camera" -> 4
        "congestion" -> 5
        else -> 6
    }

    fun clear() = storage.save("")
}

/** 폰 앱에서 쓰는 [RoadAlertStore] — 암호화 저장소(SecurePrefsFactory)를 쓴다. */
object RoadAlertPrefs {
    @Volatile private var cached: RoadAlertStore? = null

    private class SecureAlertStorage(private val kv: KeyValueStore) : RoadAlertStorage {
        override fun load(): String? = kv.getString("road_alerts_v1", null)
        override fun save(value: String) { kv.putString("road_alerts_v1", value) }
    }

    fun get(context: Context): RoadAlertStore {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext ?: context
            val store = RoadAlertStore(SecureAlertStorage(SecurePrefsFactory.getOrCreate(app)))
            cached = store
            return store
        }
    }

    fun resetForTests() { cached = null }
}
