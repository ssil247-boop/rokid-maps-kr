package com.rokid.hud.phone

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor

/**
 * v0.83 (OVERPASS-QUERY-MERGE-OPT-01): **public Overpass 2중 호출 완화 게이트**.
 *
 * [RoadFeatureClient](구조물: 지하차도·고가·교량·램프)와 [OverpassSpeedLimitClient](제한속도·차로수)가
 * 같은 ~165m 격자에서 몇 초 사이에 각각 public Overpass 를 호출하던 것을, 한쪽이 최근에 같은 격자를
 * 조회했으면 다른 쪽의 중복 호출을 건너뛰게 한다(차단 위험·호출 수 감소).
 *
 * 순수 메모리 상태이고, 오래된 항목은 90초 창을 넘으면 자동 정리된다.
 */
object OverpassSharedGate {

    /** 두 클라이언트가 공유하는 격자 크기(도) — 약 165m */
    private const val GRID_DEG = 0.0015
    /** 중복 호출로 보는 시간 창(ms) */
    const val WINDOW_MS = 90_000L

    private val lastByCell = ConcurrentHashMap<String, HashMap<String, Long>>()

    private fun cellKey(lat: Double, lng: Double): String {
        val gLat = floor(lat / GRID_DEG).toLong()
        val gLng = floor(lng / GRID_DEG).toLong()
        return "$gLat:$gLng"
    }

    /** 다른 클라이언트가 같은 격자를 [WINDOW_MS] 안에 조회했는가. */
    fun recentlyQueriedByOther(caller: String, lat: Double, lng: Double, nowMs: Long = System.currentTimeMillis()): Boolean {
        val map = lastByCell[cellKey(lat, lng)] ?: return false
        return map.any { (k, ts) -> k != caller && nowMs - ts <= WINDOW_MS }
    }

    /** 이 클라이언트가 지금 격자를 조회한다고 기록한다(오래된 항목 정리 포함). */
    fun mark(caller: String, lat: Double, lng: Double, nowMs: Long = System.currentTimeMillis()) {
        val key = cellKey(lat, lng)
        val map = lastByCell.getOrPut(key) { HashMap() }
        synchronized(map) {
            map[caller] = nowMs
            map.entries.removeIf { nowMs - it.value > WINDOW_MS }
        }
        if (lastByCell.size > 400) {
            lastByCell.entries.removeIf { (_, m) -> m.values.all { nowMs - it > WINDOW_MS } }
        }
    }

    fun clearForTests() {
        lastByCell.clear()
    }
}
