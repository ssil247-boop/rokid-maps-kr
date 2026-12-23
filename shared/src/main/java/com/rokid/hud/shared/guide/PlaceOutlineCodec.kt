package com.rokid.hud.shared.guide

import java.util.Locale

/**
 * v0.69 (8): **건물 윤곽(건물 외곽선) 직렬화** — 순수 함수.
 *
 * 폰이 OSM Overpass 에서 받은 `building` 폴리곤(위도·경도 목록)을 상태 메시지 한 줄 문자열로
 * 안경에 보낸다. 형식: `"lat,lng;lat,lng;…"` (소수 6자리, 최대 [MAX_POINTS]점).
 * 닫힌 고리는 필요할 때 [decode] 결과의 마지막 점이 첫 점과 같도록 채운다.
 *
 * 데이터가 없으면 빈 문자열이다 — 없는 건물을 지어내지 않는다.
 */
object PlaceOutlineCodec {

    const val MAX_POINTS = 40
    const val MAX_FIELD_CHARS = 1500
    const val MIN_POINTS = 3

    fun encode(points: List<DoubleArray>): String {
        if (points.size < MIN_POINTS) return ""
        // 연속 중복점 제거
        val cleaned = ArrayList<DoubleArray>(points.size)
        for (p in points) {
            if (p.size < 2) continue
            val lat = p[0]; val lng = p[1]
            if (!lat.isFinite() || !lng.isFinite()) continue
            if (lat !in 33.0..39.5 || lng !in 124.0..132.5) continue
            if (cleaned.isNotEmpty() && cleaned.last()[0] == lat && cleaned.last()[1] == lng) continue
            cleaned.add(doubleArrayOf(lat, lng))
            if (cleaned.size >= MAX_POINTS) break
        }
        if (cleaned.size < MIN_POINTS) return ""
        val text = cleaned.joinToString(";") {
            String.format(Locale.US, "%.6f,%.6f", it[0], it[1])
        }
        if (text.length > MAX_FIELD_CHARS) return ""
        return text
    }

    /** 닫힌 고리(첫 점 = 마지막 점)로 펼쳐 돌려준다. 잘못된 값이면 빈 목록. */
    fun decode(encoded: String?): List<DoubleArray> {
        val text = encoded?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        val pts = ArrayList<DoubleArray>()
        for (part in text.split(';')) {
            val kv = part.split(',')
            if (kv.size < 2) continue
            val lat = kv[0].trim().toDoubleOrNull() ?: continue
            val lng = kv[1].trim().toDoubleOrNull() ?: continue
            if (!lat.isFinite() || !lng.isFinite()) continue
            if (pts.isNotEmpty() && pts.last()[0] == lat && pts.last()[1] == lng) continue
            pts.add(doubleArrayOf(lat, lng))
            if (pts.size >= MAX_POINTS) break
        }
        if (pts.size < MIN_POINTS) return emptyList()
        // 닫힌 고리로
        if (pts.first()[0] != pts.last()[0] || pts.first()[1] != pts.last()[1]) pts.add(doubleArrayOf(pts.first()[0], pts.first()[1]))
        return pts
    }
}
