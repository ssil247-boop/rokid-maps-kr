package com.rokid.hud.shared.update

import java.security.MessageDigest
import java.util.Base64

/**
 * v2.21 — 안경 앱 APK 를 블루투스 SPP 로 나눠 보내기 위한 조각 계산·인코딩 도우미.
 *
 * 업스트림(v1.0)이 쓰던 방식(3,072바이트 조각 → Base64 → JSON `apk_chunk` 한 줄)을 그대로 따르되,
 * 받는 쪽에서 **SHA-256 으로 원본과 같은지 확인**할 수 있도록 조각 크기·개수·해시 계산을 한곳에 모았다.
 * 순수 Kotlin/JVM 이라 폰·안경·단위 테스트가 같은 코드를 쓴다.
 */
object ApkTransfer {

    /** 한 조각의 원본 바이트 수 — SPP 한 줄이 너무 길어지지 않게 3KB (Base64 로 약 4,100자) */
    const val CHUNK_BYTES = 3072

    /** 전체 조각 수 (0바이트면 0) */
    fun totalChunks(size: Long): Int =
        if (size <= 0L) 0 else ((size + CHUNK_BYTES - 1) / CHUNK_BYTES).toInt()

    fun totalChunks(bytes: ByteArray): Int = totalChunks(bytes.size.toLong())

    /** [index] 번째 조각의 바이트 구간 */
    fun chunkRange(size: Long, index: Int): IntRange {
        val from = index.coerceAtLeast(0) * CHUNK_BYTES
        val to = minOf(from + CHUNK_BYTES, size.toInt()).coerceAtLeast(from)
        return from until to
    }

    /** [index] 번째 조각을 그대로 꺼낸다 (복사본) */
    fun chunkAt(bytes: ByteArray, index: Int): ByteArray {
        val range = chunkRange(bytes.size.toLong(), index)
        return bytes.copyOfRange(range.first, range.last + 1)
    }

    /** 조각 → Base64 문자열 (JSON `apk_chunk` 의 `data`) */
    fun encodeChunk(bytes: ByteArray, index: Int): String =
        Base64.getEncoder().encodeToString(chunkAt(bytes, index))

    /** Base64 문자열 → 바이트. 깨진 값이면 null */
    fun decodeChunk(data: String): ByteArray? = try {
        Base64.getDecoder().decode(data)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun sha256Hex(bytes: ByteArray): String = sha256Hex(bytes.inputStream())

    /** 스트림을 조금씩 읽으며 SHA-256 — 8MB APK 도 메모리에 통째로 올리지 않는다 */
    fun sha256Hex(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return hex(digest.digest())
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    /** 전송 진행률(0~100) — 조각 수 기준 */
    fun progressPercent(sentChunks: Int, totalChunks: Int): Int =
        if (totalChunks <= 0) 0 else (sentChunks.coerceIn(0, totalChunks) * 100 / totalChunks)

    /** 보낸 조각들을 순서대로 이어 붙인다 (받는 쪽 재조립과 같은 규칙) */
    fun assemble(chunks: List<ByteArray>, totalSize: Long): ByteArray {
        val out = ByteArray(totalSize.toInt().coerceAtLeast(0))
        var offset = 0
        for (chunk in chunks) {
            if (offset + chunk.size > out.size) break
            chunk.copyInto(out, offset)
            offset += chunk.size
        }
        return out
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
