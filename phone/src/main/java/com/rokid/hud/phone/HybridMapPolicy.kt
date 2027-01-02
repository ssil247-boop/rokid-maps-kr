package com.rokid.hud.phone

import java.io.File
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * v6.3 (사용자 지시 1): **하이브리드 지도 데이터 경량화·최적화 결합** — 순수 Kotlin(JVM 테스트 대상).
 *
 * - 국토교통부 **표준노드링크 / 교통링크(`15025526`)** 의 공식 `max_spd`(제한속도)·`rd_rank_h`(도로등급)·
 *   `rd_type_h`·`rest_h`(높이제한)·`rest_w`(중량제한)을 **경량 인덱스**(한 줄 한 링크 CSV)로 읽어
 *   OSM `maxspeed` 누락·파싱 오류를 보강한다. 출처 표기: 공공누리 1유형(출처 표시).
 * - 정밀도로지도는 초대용량 SHP(차량 간선 위주)라 통째로 싣지 않고, 주요 교차로의 차선·정지선·횡단보도·
 *   신호기만 뽑아 쓰는 구조만 둔다(현재는 인터페이스·정책까지 — 실데이터 탑재는 다음 단계).
 * - 도보·자전거·골목·임도는 OSM/TMAP 우선 유지. **브이월드 지도 타일은 오프라인 저장 금지**(약관) —
 *   이 앱의 타일 캐시 대상에서 제외된다(`vworldTileCachingAllowed() == false`).
 *
 * 실데이터 파일은 기기에 사용자가 선택한 공식 데이터에서만 읽는다(샘플 키·비공식 크롤링 0).
 * 파일이 없으면 아무 것도 하지 않고 기존 OSM/TMAP 값으로 폴백한다.
 */
data class NodeLinkEdge(
    val linkId: String,
    val lat: Double,
    val lng: Double,
    /** 공식 최고제한속도(km/h, 0=모름) */
    val maxSpdKmh: Int,
    /** 도로 등급(예: 101 고속국도 … 숫자 코드, 0=모름) */
    val roadRank: Int = 0,
    /** 도로 유형 코드(0=모름) */
    val roadType: Int = 0,
    /** 통과 높이 제한(m, 0=제한 없음) */
    val restH: Double = 0.0,
    /** 통과 중량 제한(t, 0=제한 없음) */
    val restW: Double = 0.0
)

/** 경량 표준노드링크 인덱스 제공자 — 파일/자산에서 읽은 링크 목록. */
interface HybridRoadIndex {
    fun edgesNear(lat: Double, lng: Double, radiusM: Double): List<NodeLinkEdge>
    fun heightLimitNear(lat: Double, lng: Double, radiusM: Double = 30.0): Double
}

object HybridMapPolicy {

    /** 공공데이터 출처 표기(설정·정보 화면용) */
    const val SOURCE_LABEL = "출처: 국토교통부 표준노드링크(교통링크, 공공누리 1유형)"
    /** 경량 인덱스 파일 이름(기기 filesDir) — 사용자가 공식 데이터에서 변환해 넣는다 */
    const val INDEX_FILE_NAME = "hybrid_node_index.csv"
    /** 한 링크 검색 시 도로 폭 여유(m) */
    const val MATCH_RADIUS_M = 25.0
    /**
     * v0.99 (#5 `v0.99-NODELINK-HYBRID-INDEX-01`): **중점 1점/링크 커버리지 보정 — 적응 매칭 반경**.
     *
     * 번들 인덱스는 링크 폴리라인 **선상 중점 1점/링크**다(고속 링크 평균 462m·중앙값 464m, 인천 도시부 중앙값 54m).
     * 25m 고정 반경이면 커버리지 이론치가 고속 10.5%·인천 32.1% 로 너무 낮아 공식 IC 좌표(계양IC 88m·판교JCT 67.9m)도
     * 대부분 미매칭된다. 그래서 등급별 **적응 반경**(고속국도·도시고속도로 150m · 일반 등급 60m)으로 넓혀
     * 부평IC·서인천IC·계양IC·판교JCT 가 실제로 매칭되게 한다. 이는 어림 보정이며, 링크 길이 자체를 저장하지는 않는다.
     * `filesDir/hybrid_node_index.csv` 로더는 [FileHybridRoadIndex.load] 가 우선하고, 없으면 앱 `assets/hybrid_node_index.csv`
     * (고속 32,508 + 인천 수도권 82,544 중복 1,613 제거 = 고유 113,439행, 5.13 MB)를 쓴다.
     */
    const val ADAPTIVE_HIGHWAY_RADIUS_M = 150.0
    const val ADAPTIVE_METRO_RADIUS_M = 60.0

    /** v0.99 (#5): 도로 등급별 적응 매칭 반경(m) — 101 고속국도·102 도시고속도로 150m, 그 밖 60m. */
    fun adaptiveMatchRadiusM(roadRank: Int): Double =
        if (roadRank == 101 || roadRank == 102) ADAPTIVE_HIGHWAY_RADIUS_M else ADAPTIVE_METRO_RADIUS_M

    /** v0.99 (#5): 등급별 적응 반경 안의 링크 — 가까운 순. */
    fun edgesNearAdaptive(edges: List<NodeLinkEdge>, lat: Double, lng: Double): List<NodeLinkEdge> =
        edges.filter { distanceM(lat, lng, it.lat, it.lng) <= adaptiveMatchRadiusM(it.roadRank) }
            .sortedBy { distanceM(lat, lng, it.lat, it.lng) }

    /** v0.99 (#5): 적응 반경 안 가장 가까운 링크의 제한속도(없으면 −1). */
    fun limitNearAdaptive(edges: List<NodeLinkEdge>, lat: Double, lng: Double): Int =
        edgesNearAdaptive(edges, lat, lng).firstOrNull { it.maxSpdKmh in 20..140 }?.maxSpdKmh ?: -1

    /** v0.99 (#5): 적응 반경 안 가장 가까운 링크의 높이 제한(m, 없으면 0). */
    fun heightLimitNearAdaptive(edges: List<NodeLinkEdge>, lat: Double, lng: Double): Double =
        edgesNearAdaptive(edges, lat, lng).firstOrNull { it.restH > 0.5 }?.restH ?: 0.0

    /** 브이월드 지도 타일은 약관상 오프라인 저장 금지 — 캐시 대상에서 제외(항상 false). */
    fun vworldTileCachingAllowed(): Boolean = false

    /** OSM/TMAP 이 모두 이상치거나 없을 때 공식 표준노드링크 제한속도를 보조로 쓴다. */
    fun nodeLinkLimitKmh(osmKmh: Int, tmapKmh: Int, nodeLinkKmh: Int): Int {
        if (nodeLinkKmh !in 5..140) return -1
        // OSM·TMAP 에서 이미 나온 값이 공식값과 크게 다르면(오류 가능) 공식값을 우선한다.
        val osmOk = osmKmh in 5..140
        val tmapOk = tmapKmh in 5..140
        if (!osmOk && !tmapOk) return nodeLinkKmh
        val ref = if (osmOk) osmKmh else tmapKmh
        return if (kotlin.math.abs(ref - nodeLinkKmh) > 20) nodeLinkKmh else ref
    }

    /** 높이 제한이 있는 구간인지 — 예: 터널·교량 앞, 제한 3.5m 미만 차량 경고. */
    fun hasHeightRestriction(restH: Double): Boolean = restH.isFinite() && restH > 0.5

    /** 한 줄 CSV 해석: `linkId,lat,lng,maxSpd,roadRank,roadType,restH,restW` (모르는 값 빈칸/0 허용). */
    fun parseLine(line: String): NodeLinkEdge? {
        val t = line.trim()
        if (t.isEmpty() || t.startsWith("#")) return null
        val p = t.split(",").map { it.trim() }
        if (p.size < 4) return null
        val lat = p[1].toDoubleOrNull() ?: return null
        val lng = p[2].toDoubleOrNull() ?: return null
        if (lat !in 33.0..39.0 || lng !in 124.0..132.0) return null // 국내 권역만
        return NodeLinkEdge(
            linkId = p[0],
            lat = lat,
            lng = lng,
            maxSpdKmh = p.getOrNull(3)?.toIntOrNull() ?: 0,
            roadRank = p.getOrNull(4)?.toIntOrNull() ?: 0,
            roadType = p.getOrNull(5)?.toIntOrNull() ?: 0,
            restH = p.getOrNull(6)?.toDoubleOrNull() ?: 0.0,
            restW = p.getOrNull(7)?.toDoubleOrNull() ?: 0.0
        )
    }

    /** 경량 인덱스 텍스트 전체 해석. */
    fun decodeIndex(text: String, maxLines: Int = 200_000): List<NodeLinkEdge> {
        val out = ArrayList<NodeLinkEdge>()
        var n = 0
        for (line in text.lineSequence()) {
            if (n >= maxLines) break
            n++
            parseLine(line)?.let { out.add(it) }
        }
        return out
    }

    /** 위경도 간 거리(m) — 가까운 링크 검색용(등방 근사). */
    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dy = (lat2 - lat1) * 111_320.0
        val dx = (lng2 - lng1) * 111_320.0 * cos(Math.toRadians(lat1))
        return sqrt(dx * dx + dy * dy)
    }

    /** 반경 안 링크 — 가까운 순. */
    fun edgesNear(edges: List<NodeLinkEdge>, lat: Double, lng: Double, radiusM: Double): List<NodeLinkEdge> =
        edges.filter { distanceM(lat, lng, it.lat, it.lng) <= radiusM }
            .sortedBy { distanceM(lat, lng, it.lat, it.lng) }

    /** 반경 안 링크 중 가장 가까운 링크의 제한속도(없으면 -1). */
    fun limitNear(edges: List<NodeLinkEdge>, lat: Double, lng: Double, radiusM: Double = MATCH_RADIUS_M): Int {
        val near = edgesNear(edges, lat, lng, radiusM)
        return near.firstOrNull { it.maxSpdKmh in 5..140 }?.maxSpdKmh ?: -1
    }

    /** 반경 안 링크 중 가장 낮은 높이 제한(m, 없으면 0). */
    fun heightLimitNear(edges: List<NodeLinkEdge>, lat: Double, lng: Double, radiusM: Double = MATCH_RADIUS_M): Double {
        val near = edgesNear(edges, lat, lng, radiusM).filter { it.restH > 0.5 }
        return near.minOfOrNull { it.restH } ?: 0.0
    }
}

/**
 * v6.3 → v0.99 (#5): 경량 표준노드링크 인덱스 제공자.
 * - `filesDir/hybrid_node_index.csv` 가 있으면 **항상 그것을 우선**한다(사용자 덮어쓰기 보존).
 * - 없으면 앱 `assets/hybrid_node_index.csv` 폴백([load] 의 assetText 공급자)을 쓴다.
 */
class FileHybridRoadIndex(
    private val edges: List<NodeLinkEdge>,
    /** v0.99 (#5): 어느 경로에서 읽었는지 — `filesDir` | `assets` | `""` (진단·테스트용) */
    val source: String = ""
) : HybridRoadIndex {
    override fun edgesNear(lat: Double, lng: Double, radiusM: Double): List<NodeLinkEdge> =
        HybridMapPolicy.edgesNear(edges, lat, lng, radiusM)

    override fun heightLimitNear(lat: Double, lng: Double, radiusM: Double): Double =
        HybridMapPolicy.heightLimitNear(edges, lat, lng, radiusM)

    /** v0.99 (#5): 중점 1점/링크 커버리지 보정 — 등급별 적응 반경 조회. */
    fun edgesNearAdaptive(lat: Double, lng: Double): List<NodeLinkEdge> =
        HybridMapPolicy.edgesNearAdaptive(edges, lat, lng)

    fun limitNearAdaptive(lat: Double, lng: Double): Int =
        HybridMapPolicy.limitNearAdaptive(edges, lat, lng)

    fun heightLimitNearAdaptive(lat: Double, lng: Double): Double =
        HybridMapPolicy.heightLimitNearAdaptive(edges, lat, lng)

    fun edgeCount(): Int = edges.size

    companion object {
        /** 최대 파일 크기 40 MiB · 최대 줄 수 200,000 */
        const val MAX_BYTES = 40L * 1024 * 1024
        const val MAX_LINES = 200_000

        /** v0.99 (#5): 텍스트 → 인덱스. 40 MiB·200,000줄 한도 안일 때만. */
        fun fromText(text: String, source: String = ""): FileHybridRoadIndex? {
            return try {
                if (text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
                if (text.count { it == '\n' } + 1 > MAX_LINES) return null
                val edges = HybridMapPolicy.decodeIndex(text, MAX_LINES)
                if (edges.isEmpty()) null else FileHybridRoadIndex(edges, source)
            } catch (_: Exception) {
                null
            }
        }

        /**
         * v6.3: `filesDir/hybrid_node_index.csv` 우선(사용자 파일 덮어쓰기 보존).
         * v0.99 (#5): 없으면 [assetText] 폴백(앱 번들 `assets/hybrid_node_index.csv`). 둘 다 없으면 null.
         */
        fun load(filesDir: File, assetText: (() -> String?)? = null): FileHybridRoadIndex? {
            return try {
                val f = File(filesDir, HybridMapPolicy.INDEX_FILE_NAME)
                if (f.exists()) {
                    if (f.length() <= 0L || f.length() > MAX_BYTES) return null
                    val edges = HybridMapPolicy.decodeIndex(f.readText(Charsets.UTF_8), MAX_LINES)
                    if (edges.isNotEmpty()) return FileHybridRoadIndex(edges, "filesDir")
                }
                val txt = try { assetText?.invoke() } catch (_: Exception) { null }
                if (!txt.isNullOrEmpty()) fromText(txt, "assets") else null
            } catch (_: Exception) {
                null
            }
        }
    }
}
