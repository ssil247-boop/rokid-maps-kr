package com.rokid.hud.glasses

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * v2.18: OutlineFilter 검증.
 *
 * - 주행(`majorOnly = true`) = **도로 단선 모드**: 건물은 한 개도 그리지 않고, 도로 채움색만 1px 중심선으로.
 * - 도보(`majorOnly = false`) = v2.17 윤곽선 모드(세선화·끊김 보간·파편 제거·밝기 균일화).
 *
 * 순수 배열 연산이라 안드로이드 없이 돌릴 수 있다. 안드로이드 단위 테스트 클래스패스에는 javax.imageio 가
 * 없어서, 실제 OSM 타일은 `tools/outline_preview.py` 가 만든 **raw ARGB(`>ii` + w*h int, 빅엔디언)** 파일
 * (`/workspace/tmp/outline-preview/input_*.bin`)로 읽고, 결과도 같은 형식(`out_*.bin`)으로 써서
 * 파이썬이 PNG 미리보기로 바꾼다.
 */
class OutlineFilterTest {

    private val bg = 0xFFF2EFE9.toInt()       // OSM 바탕(밝은 베이지)
    private val building = 0xFFD9D0C9.toInt() // 건물(저대비 회색)
    private val roadWhite = 0xFFFFFFFF.toInt() // 흰 도로 채움
    // OSM 밝은 타일의 도로 테두리(중간 회색 #D2D1CE) — 흰 도로보다 어두워 도로 마스크에 들어오지 않는다.
    private val roadCasing = 0xFFD2D1CE.toInt()
    private val labelInk = 0xFF3C3C3C.toInt()   // 지도 글자 잉크

    private fun newTile(w: Int, h: Int): IntArray = IntArray(w * h) { bg }

    private fun fill(px: IntArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        for (y in y0..y1) for (x in x0..x1) px[y * w + x] = color
    }

    private fun frame(px: IntArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        for (x in x0..x1) { px[y0 * w + x] = color; px[y1 * w + x] = color }
        for (y in y0..y1) { px[y * w + x0] = color; px[y * w + x1] = color }
    }

    /** 결과에서 켜진(선) 픽셀 수 */
    private fun lit(out: IntArray): Int = out.count { it != 0 }

    /** 선이 켜졌는지(알파 255, 초록 계열) */
    private fun isLine(out: IntArray, w: Int, x: Int, y: Int): Boolean {
        val c = out[y * w + x]
        return (c ushr 24) == 0xFF
    }

    // ── 주행: 도로 단선 모드 (v2.18) ────────────────────────────────────────

    @Test
    fun `주행 - 건물은 한 개도 그리지 않는다`() {
        val w = 96; val h = 96
        val px = newTile(w, h)
        frame(px, w, 4, 4, 14, 14, building)     // 자잘한 건물
        frame(px, w, 30, 30, 80, 80, building)   // 큰 아파트 블록
        fill(px, w, 20, 20, 60, 60, building)    // 채워진 상가 블록

        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = true)
        assertEquals("도로가 없는 타일에서는 아무 선도 남으면 안 된다", 0, lit(out))
    }

    @Test
    fun `주행 - 흰 도로만 1px 중심선 한 줄로 남는다`() {
        val w = 128; val h = 64
        val px = newTile(w, h)
        // 도로: 회색 테두리(위·아래) + 흰 채움 6px
        fill(px, w, 0, 19, 127, 19, roadCasing)
        fill(px, w, 0, 20, 127, 25, roadWhite)
        fill(px, w, 0, 26, 127, 26, roadCasing)

        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = true)
        assertTrue("도로가 선으로 남아야 한다", lit(out) > 60)
        // 세로 한 줄(중심선)만 남아야 한다: 각 열에서 켜진 픽셀은 1개 이하.
        var maxPerColumn = 0
        for (x in 20..108) {
            var c = 0
            for (y in 0 until h) if (isLine(out, w, x, y)) c++
            if (c > maxPerColumn) maxPerColumn = c
        }
        assertTrue("도로 하나가 여러 줄로 겹치면 안 된다(열당 최대 $maxPerColumn)", maxPerColumn <= 1)
        // 도로 안쪽(중심)에 선이 있어야 한다.
        val col = 64
        val ys = (0 until h).filter { isLine(out, w, col, it) }
        assertEquals("중심선은 한 점", 1, ys.size)
        assertTrue("선은 도로 폭 안(19~26)에 있어야 한다: ${ys.firstOrNull()}", ys[0] in 19..26)
    }

    @Test
    fun `주행 - 넓은 흰 주차장은 사각형으로 남지 않는다`() {
        val w = 128; val h = 128
        val px = newTile(w, h)
        fill(px, w, 20, 20, 99, 99, roadWhite)     // 80x80 흰 주차장
        fill(px, w, 0, 108, 127, 113, roadWhite)    // 아래를 지나는 도로

        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = true)
        var insidePlaza = 0
        for (y in 18..101) for (x in 18..101) if (isLine(out, w, x, y)) insidePlaza++
        assertEquals("주차장은 건물처럼 남지 않아야 한다", 0, insidePlaza)
        assertTrue("지나가는 도로는 선으로 남아야 한다", lit(out) > 60)
    }

    @Test
    fun `주행 - 도로 위 도로명 글자는 선을 흔들지 않는다`() {
        val w = 128; val h = 64
        val px = newTile(w, h)
        fill(px, w, 0, 20, 127, 25, roadWhite)
        val clean = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = true)

        // 도로 위에 글자 잉크를 얹는다.
        for (i in 0 until 6) {
            val x0 = 24 + i * 12
            fill(px, w, x0, 21, x0 + 7, 22, labelInk)
            fill(px, w, x0, 24, x0 + 7, 25, labelInk)
        }
        val inked = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = true)
        val diff = kotlin.math.abs(lit(clean) - lit(inked))
        assertTrue("글자 때문에 선 길이가 크게 달라지면 안 된다(clean=${lit(clean)}, inked=${lit(inked)})", diff < lit(clean) / 3)
    }

    @Test
    fun `주행 - 도로 색 분류 - 바탕과 건물은 도로가 아니다`() {
        assertTrue(OutlineFilter.isRoadColor(roadWhite))
        assertTrue("보조간선 연노랑", OutlineFilter.isRoadColor(0xFFF7FABF.toInt()))
        assertTrue("주간선 주황", OutlineFilter.isRoadColor(0xFFFCD6A4.toInt()))
        assertTrue("고속도로 분홍", OutlineFilter.isRoadColor(0xFFE892A2.toInt()))
        assertTrue("바탕(베이지)은 도로가 아니다", !OutlineFilter.isRoadColor(bg))
        assertTrue("건물(회갈색)은 도로가 아니다", !OutlineFilter.isRoadColor(building))
        assertTrue("건물(진한 회갈색)은 도로가 아니다", !OutlineFilter.isRoadColor(0xFFC4B6AB.toInt()))
        assertTrue("도로 테두리 회색은 도로 채움이 아니다", !OutlineFilter.isRoadColor(roadCasing))
        assertTrue("풀밭(연녹색)은 도로가 아니다", !OutlineFilter.isRoadColor(0xFFEEF0D5.toInt()))
        assertTrue("공원(녹색)은 도로가 아니다", !OutlineFilter.isRoadColor(0xFFC8FACC.toInt()))
    }

    // ── 도보: v2.17 윤곽선 모드 ─────────────────────────────────────────────

    @Test
    fun `도보 - 안쪽 채움 없음, 켜진 픽셀은 모두 190 이상 밝기`() {
        val w = 64; val h = 64
        val px = newTile(w, h)
        frame(px, w, 10, 10, 50, 50, building)   // 큰 건물 윤곽선
        fill(px, w, 0, 32, 63, 33, roadCasing)    // 도로

        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = false)
        for (i in out.indices) {
            val c = out[i]
            if (c == 0) continue
            assertEquals("알파는 255 여야 한다", 0xFF, (c ushr 24) and 0xFF)
            assertEquals("빨강 채널은 0(초록 단색)", 0, (c ushr 16) and 0xFF)
            val g = (c ushr 8) and 0xFF
            assertTrue("선 밝기 $g 는 190 이상이어야 한다", g >= OutlineFilter.EDGE_MIN_VALUE)
            assertEquals("파랑은 v*0.4 근처", (g * 102) / 255, c and 0xFF)
        }
        assertEquals("안쪽(건물 내부)은 투명해야 한다", 0, out[30 * w + 30])
        assertEquals("바탕은 투명해야 한다", 0, out[5 * w + 5])
    }

    @Test
    fun `도보 - 지도 글자 잉크는 윤곽선을 만들지 않는다`() {
        val w = 64; val h = 64
        val px = newTile(w, h)
        for (row in 0..3) {
            val y = 12 + row * 8
            for (x in 10..40) if (x % 6 != 0) px[y * w + x] = labelInk
        }
        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = false)
        var litInText = 0
        for (y in 8..40) for (x in 8..42) if (isLine(out, w, x, y)) litInText++
        assertTrue("글자 자리에 윤곽선이 남으면 안 된다: $litInText px", litInText == 0)
    }

    @Test
    fun `도보 - 아주 작은 글자 파편은 지우고 긴 선은 남긴다`() {
        val w = 96; val h = 96
        val px = newTile(w, h)
        frame(px, w, 5, 5, 12, 12, building)     // 8x8 글자/아이콘 파편
        fill(px, w, 40, 20, 40, 90, building)     // 긴 건물 벽

        val walk = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = false)
        var fragmentLit = 0
        for (y in 3..14) for (x in 3..14) if (isLine(walk, w, x, y)) fragmentLit++
        assertEquals("8px 이하 고립 파편은 모두 지워져야 한다", 0, fragmentLit)
        assertTrue("긴 벽 윤곽선은 남아야 한다", lit(walk) > 60)
    }

    @Test
    fun `도보 - 1px 끊김이 이어진다(점선 보간)`() {
        val w = 80; val h = 40
        val px = newTile(w, h)
        fill(px, w, 5, 20, 30, 20, roadCasing)   // 선
        fill(px, w, 32, 20, 70, 20, roadCasing)  // 1px 구멍(31) 뒤 선

        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = false)
        val bridged = isLine(out, w, 31, 19) || isLine(out, w, 31, 20) || isLine(out, w, 31, 21)
        assertTrue("구멍이 있던 열(31)의 선이 이어져야 한다", bridged)
    }

    @Test
    fun `도보 - 굵게 뭉개진 띠는 2x2 채움 없이 얇게 정돈된다`() {
        val w = 96; val h = 96
        val px = newTile(w, h)
        for (y in 0 until h) {
            for (x in 40..45) px[y * w + x] = 0xFF8A8178.toInt()
            for (x in 46..49) px[y * w + x] = 0xFFBDB4AB.toInt()
        }
        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = false)
        assertTrue("선이 검출되어야 한다", lit(out) > 0)
        var fullBlocks = 0
        for (y in 0 until h - 1) for (x in 0 until w - 1) {
            if (isLine(out, w, x, y) && isLine(out, w, x + 1, y) &&
                isLine(out, w, x, y + 1) && isLine(out, w, x + 1, y + 1)
            ) fullBlocks++
        }
        assertEquals("세선화 뒤에는 2x2 채움 블록이 없어야 한다", 0, fullBlocks)
    }

    @Test
    fun `도보 - 끊긴 선이 파편 제거로 통째로 사라지지 않는다`() {
        val w = 128; val h = 128
        val px = newTile(w, h)
        for (k in 10..100) {
            val x = k; val y = k
            px[y * w + x] = roadCasing
            if (k % 7 != 0) px[y * w + x - 1] = roadCasing
        }
        val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = false)
        var onPath = 0
        for (k in 10..100) {
            var found = false
            for (dy in -1..1) for (dx in -1..1) if (isLine(out, w, k + dx, k + dy)) found = true
            if (found) onPath++
        }
        assertTrue("대각 점선이 대부분 이어져야 한다: $onPath/91", onPath >= 60)
    }

    // ── 실제 타일 미리보기 ──────────────────────────────────────────────────

    @Test
    fun `실제 타일 미리보기 생성(준비된 경우에만)`() {
        val dir = File(System.getenv("OUTLINE_PREVIEW_DIR") ?: "/workspace/tmp/outline-preview")
        val tiles = dir.listFiles { f -> f.isFile && f.name.startsWith("input") && f.name.endsWith(".bin") }
            ?.sortedBy { it.name } ?: emptyList()
        if (tiles.isEmpty()) {
            println("미리보기 타일 없음 — 건너뜀: ${dir.absolutePath}")
            return
        }
        for (tile in tiles) {
            val (w, h, px) = readRaw(tile)
            val base = tile.name.removePrefix("input").removeSuffix(".bin").trim('_', '-')
            for (major in listOf(true, false)) {
                val t0 = System.nanoTime()
                val out = OutlineFilter.toOutlinePixels(px, w, h, majorOnly = major)
                val ms = (System.nanoTime() - t0) / 1_000_000
                val name = "out_${base}_" + if (major) "drive" else "walk"
                writeRaw(File(dir, "$name.bin"), w, h, out)
                val litCount = out.count { it != 0 }
                println("$name lit=$litCount (${(litCount * 100) / (w * h)}%) ${ms}ms")
                // 주행(도로 단선)은 확대·시골 타일에서 선이 적을 수 있어 하한을 낮게 잡는다.
                val minLit = if (major) 100 else w * h / 200
                assertTrue("$name: 빈 화면이면 안 된다", litCount > minLit)
                // 도보(건물 윤곽선)는 도심 타일에서 촘촘해 1/3 까지 허용한다.
                assertTrue("$name: 화면이 새까맣게 덮이면 안 된다", litCount < w * h / 3)
            }
        }
    }

    private fun readRaw(f: File): Triple<Int, Int, IntArray> {
        DataInputStream(f.inputStream().buffered()).use { `in` ->
            val w = `in`.readInt()
            val h = `in`.readInt()
            val px = IntArray(w * h) { `in`.readInt() }
            return Triple(w, h, px)
        }
    }

    private fun writeRaw(f: File, w: Int, h: Int, px: IntArray) {
        DataOutputStream(f.outputStream().buffered()).use { out ->
            out.writeInt(w)
            out.writeInt(h)
            for (p in px) out.writeInt(p)
        }
    }
}
