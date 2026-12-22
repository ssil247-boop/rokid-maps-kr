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

/** 기기 파일(`filesDir/hybrid_node_index.csv`)에서 경량 인덱스를 읽는 기본 제공자. 없으면 null. */
class FileHybridRoadIndex(private val edges: List<NodeLinkEdge>) : HybridRoadIndex {
    override fun edgesNear(lat: Double, lng: Double, radiusM: Double): List<NodeLinkEdge> =
        HybridMapPolicy.edgesNear(edges, lat, lng, radiusM)

    override fun heightLimitNear(lat: Double, lng: Double, radiusM: Double): Double =
        HybridMapPolicy.heightLimitNear(edges, lat, lng, radiusM)

    companion object {
        /** 파일이 있으면 읽고, 없으면 null(기존 OSM/TMAP 값만 사용). */
        fun load(filesDir: File): FileHybridRoadIndex? {
            return try {
                val f = File(filesDir, HybridMapPolicy.INDEX_FILE_NAME)
                if (!f.exists() || f.length() <= 0L || f.length() > 40L * 1024 * 1024) return null
                val edges = HybridMapPolicy.decodeIndex(f.readText(Charsets.UTF_8))
                if (edges.isEmpty()) null else FileHybridRoadIndex(edges)
            } catch (_: Exception) {
                null
            }
        }
    }
}
