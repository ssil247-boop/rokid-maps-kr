package com.rokid.hud.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream

/**
 * v2.22: 내장 어린이보호구역 DB(KSZ1) 파서·조회 테스트.
 *
 * 실제 asset 은 안드로이드 기기에서만 열리므로, 여기서는 같은 형식의 바이너리를 테스트에서 만들어 쓴다.
 * (형식은 `tools/build_kr_school_zone_db.py` 와 1:1)
 */
class KoreaSchoolZoneDbTest {

    private data class Row(val lat: Double, val lng: Double, val kind: Int, val radiusM: Int, val name: String)

    private fun buildKsZ1(rows: List<Row>, gzip: Boolean = true): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        out.write("KSZ1".toByteArray(Charsets.US_ASCII))
        out.write(1) // version
        out.write(0) // reserved
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(rows.size).array())
        for (r in rows) {
            val name = r.name.toByteArray(Charsets.UTF_8)
            val head = ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
            head.putInt(Math.round(r.lat * 1e7).toInt())
            head.putInt(Math.round(r.lng * 1e7).toInt())
            head.put(r.kind.toByte())
            head.put((r.radiusM / 10).toByte())
            head.put(name.size.toByte())
            out.write(head.array())
            out.write(name)
        }
        val bytes = out.toByteArray()
        if (!gzip) return ByteArrayInputStream(bytes)
        val gz = ByteArrayOutputStream()
        GZIPOutputStream(gz).use { it.write(bytes) }
        return ByteArrayInputStream(gz.toByteArray())
    }

    @Test
    fun `KSZ1 바이너리를 읽어 조회한다`() {
        val rows = listOf(
            Row(37.5726, 127.0035, SchoolZone.KIND_ELEMENTARY, 150, "효제초등학교"),
            Row(37.5747, 126.9615, SchoolZone.KIND_KINDERGARTEN, 150, "린덴바움유치원"),
            Row(37.60, 127.10, SchoolZone.KIND_DAYCARE, 150, "먼어린이집")
        )
        val db = KoreaSchoolZoneDb.parse(buildKsZ1(rows, gzip = true))
        assertEquals(3, db.count)

        val near = db.getZonesNear(37.5727, 127.0036, 300.0)
        assertEquals(1, near.size)
        assertEquals("효제초등학교", near[0].name)
        assertEquals(SchoolZone.KIND_ELEMENTARY, near[0].kind)
        assertEquals(150, near[0].radiusM)

        // 반경은 "구역 자체 반경"도 함께 본다 — 50m 로 물어도 내가 그 구역의 150m 안이면 돌려준다(구역 안 판정).
        assertEquals(1, db.getZonesNear(37.5727, 127.0036, 50.0).size)
        // 다른 구역(약 3.6km 떨어짐)은 300m 조회에 나오지 않는다
        assertTrue(db.getZonesNear(37.5727, 127.0036, 300.0).none { it.name == "먼어린이집" })
        // 좌표 (0,0) 은 조회하지 않는다
        assertTrue(db.getZonesNear(0.0, 0.0).isEmpty())
    }

    @Test
    fun `gzip 이 아닌 원본도 읽는다`() {
        val rows = listOf(Row(37.5, 127.0, SchoolZone.KIND_OTHER, 200, "테스트보호구역"))
        val db = KoreaSchoolZoneDb.parse(buildKsZ1(rows, gzip = false))
        assertEquals(1, db.count)
        assertEquals(200, db.getZonesNear(37.5, 127.0, 100.0)[0].radiusM)
    }

    @Test
    fun `표시 문구는 시설 이름 뒤에 어린이보호구역을 붙인다`() {
        val z = SchoolZone(37.5, 127.0, "효제초등학교", SchoolZone.KIND_ELEMENTARY)
        assertEquals("효제초등학교 어린이보호구역", z.displayName)
        assertEquals("초등학교", z.kindLabel)
        val noName = z.copy(name = "")
        assertEquals("어린이보호구역", noName.displayName)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `magic 이 다르면 거부한다`() {
        KoreaSchoolZoneDb.parse(ByteArrayInputStream("XXXX\u0001\u0000\u0000\u0000\u0000\u0000".toByteArray(Charsets.ISO_8859_1)))
    }
}
