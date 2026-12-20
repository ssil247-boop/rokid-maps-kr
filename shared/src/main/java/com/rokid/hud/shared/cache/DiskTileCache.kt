package com.rokid.hud.shared.cache

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

class DiskTileCache(
    context: Context,
    private var maxSizeBytes: Long = 100L * 1024 * 1024,
    dirName: String = CACHE_DIR_NAME
) {

    companion object {
        private const val TAG = "DiskTileCache"
        private const val CACHE_DIR_NAME = "map_tiles"
        /** 지도 타일 캐시 유효기간 — 7일이 지나면 자동 만료되어 새 지도 데이터를 다시 받는다. */
        const val TILE_TTL_MS = 7L * 24 * 60 * 60 * 1000
    }

    private val cacheDir = File(context.cacheDir, dirName)
    private val executor = Executors.newSingleThreadExecutor()

    init {
        cacheDir.mkdirs()
    }

    fun get(z: Int, x: Int, y: Int): ByteArray? {
        val file = tileFile(z, x, y)
        if (!file.exists()) return null
        return try {
            // lastModified 는 "내려받은 시각" — 7일 TTL 이 지난 타일은 지우고 새로 받아오게 한다.
            // (읽을 때마다 갱신하지 않으므로 조회해도 TTL 이 연장되지 않는다)
            if (System.currentTimeMillis() - file.lastModified() > TILE_TTL_MS) {
                file.delete()
                return null
            }
            file.readBytes()
        } catch (e: Exception) {
            Log.w(TAG, "Read tile $z/$x/$y failed: ${e.message}")
            null
        }
    }

    fun put(z: Int, x: Int, y: Int, bytes: ByteArray) {
        executor.execute {
            try {
                val file = tileFile(z, x, y)
                file.parentFile?.mkdirs()
                // v6.0 C5-05: 임시 파일에 쓰고 rename(원자적 교체) — 읽는 스레드가 잘린 PNG 를 보지 않게
                val tmp = File(file.parentFile, "${file.name}.${Thread.currentThread().id}.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) {
                    try { file.delete() } catch (_: Exception) {}
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                        tmp.delete()
                    }
                }
                evictIfNeeded()
            } catch (e: Exception) {
                Log.w(TAG, "Write tile $z/$x/$y failed: ${e.message}")
            }
        }
    }

    fun clear() {
        executor.execute {
            try {
                cacheDir.deleteRecursively()
                cacheDir.mkdirs()
                Log.i(TAG, "Cache cleared")
            } catch (e: Exception) {
                Log.w(TAG, "Clear cache failed: ${e.message}")
            }
        }
    }

    fun sizeBytes(): Long {
        return cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun updateMaxSize(mb: Int) {
        maxSizeBytes = mb.toLong() * 1024 * 1024
        executor.execute { evictIfNeeded() }
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    private fun tileFile(z: Int, x: Int, y: Int): File {
        return File(cacheDir, "$z/$x/$y.png")
    }

    private fun evictIfNeeded() {
        try {
            val now = System.currentTimeMillis()
            val files = cacheDir.walkTopDown().filter { it.isFile }.toMutableList()
            // 1) 7일 TTL 이 지난 타일은 크기와 무관하게 먼저 지운다 (지도 데이터 현행화).
            files.removeAll { f ->
                val expired = now - f.lastModified() > TILE_TTL_MS
                if (expired) f.delete()
                expired
            }
            var totalSize = files.sumOf { it.length() }
            if (totalSize <= maxSizeBytes) return

            // 2) 오래전에 받은 타일부터 지워 크기 한도에 맞춘다.
            files.sortBy { it.lastModified() }
            for (file in files) {
                if (totalSize <= maxSizeBytes) break
                val size = file.length()
                if (file.delete()) {
                    totalSize -= size
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Eviction failed: ${e.message}")
        }
    }
}
