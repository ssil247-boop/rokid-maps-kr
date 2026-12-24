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

    /**
     * v0.71 (APT-01): **밝기 레이어가 있는 여러 도형** 직렬화 — `"1:lat,lng;…|2:lat,lng;…|3:…"`.
     * level 1=100%, 2=40%, 3=22%. 전체 길이가 [maxChars] 를 넘으면 뒤(흐린 레이어)부터 덜어낸다.
     * 도형이 없으면 빈 문자열.
     */
    fun encodeLayered(layers: List<Pair<Int, List<DoubleArray>>>, maxChars: Int = 1500): String {
        val parts = ArrayList<String>()
        for ((level, pts) in layers) {
            val enc = encode(pts)
            if (enc.isEmpty()) continue
            val lv = level.coerceIn(1, 3)
            parts.add("$lv:$enc")
        }
        while (parts.isNotEmpty() && parts.joinToString("|").length > maxChars) {
            parts.removeAt(parts.size - 1)
        }
        return parts.joinToString("|")
    }

    /**
     * v0.71 (APT-01): 레이어 문자열을 `(level, 점 목록)` 으로 되돌린다.
     * 레벨 접두가 없는 v0.69 형식(`lat,lng;…`)은 level 1 도형 하나로 읽는다.
     */
    fun decodeLayered(encoded: String?): List<Pair<Int, List<DoubleArray>>> {
        val text = encoded?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<Pair<Int, List<DoubleArray>>>()
        for (part in text.split('|')) {
            val p = part.trim()
            if (p.isEmpty()) continue
            val colon = p.indexOf(':')
            if (colon in 1..2 && p.substring(0, colon).toIntOrNull() != null) {
                val lv = p.substring(0, colon).toInt().coerceIn(1, 3)
                val pts = decode(p.substring(colon + 1))
                if (pts.isNotEmpty()) out.add(lv to pts)
            } else {
                val pts = decode(p)
                if (pts.isNotEmpty()) out.add(1 to pts)
            }
        }
        return out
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
