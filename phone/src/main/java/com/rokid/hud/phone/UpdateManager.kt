package com.rokid.hud.phone

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.rokid.hud.shared.update.ApkTransfer
import com.rokid.hud.shared.update.ReleaseInfo
import com.rokid.hud.shared.update.ReleaseManifest
import com.rokid.hud.shared.update.UpdatePolicy
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * v2.21 — GitHub Release `apk-latest` 를 확인하고, 폰 앱은 직접 설치하고, 안경 앱은 블루투스로 밀어 준다.
 *
 * · 확인: `https://api.github.com/repos/ssil247-boop/rokid-maps-kr/releases/tags/apk-latest` (공개 API, 토큰 없음)
 *   → 본문의 `VERSION_CODE=23` / `VERSION_NAME=2.21` 으로 버전 비교, 자산의 `size`·`updated_at` 표시
 * · 내려받기: 릴리스의 `sha256.txt` 를 먼저 받아 해시를 읽고, APK 를 받으면서 SHA-256 을 계산해 대조한다.
 *   대조에 실패한 파일은 지우고 설치하지 않는다.
 *   **CDN·프록시가 압축을 걸면 받은 바이트가 원본과 달라져 SHA-256 이 어긋나므로 `Accept-Encoding: identity` 로 받는다.**
 * · 설치: `FileProvider` URI + `ACTION_VIEW` 로 안드로이드 패키지 설치 화면을 연다.
 *
 * 파일은 앱 전용 저장소(`files/updates/`)에만 두고, 내려받은 버전을 `*.version` 파일로 기억한다.
 */
class UpdateManager(private val context: Context) {

    companion object {
        private const val TAG = "HudMapsUpdate"
        const val RELEASE_API =
            "https://api.github.com/repos/ssil247-boop/rokid-maps-kr/releases/tags/apk-latest"
        private const val TIMEOUT_MS = 20_000
        private const val JSON_LIMIT = 1_000_000
        private const val SHA_LIMIT = 64 * 1024
        private val RELEASE_TTL_MS = 10 * 60_000L
        /** v5.0: 자동 펌업 경로가 새 APK 를 내려받으려 할 때 보여 주는 문구(비밀번호 원문 없음) */
        const val PASSWORD_REQUIRED_MESSAGE =
            "새 APK 내려받기에는 펌업 비밀번호가 필요합니다 — ⚙️ → 🔄 펌업에서 직접 시작하세요"
        /** v6.0 U6-05: 내려받기 동시 실행 금지(같은 *.part 경합으로 잘린 APK 가 교체되는 것을 막는다) */
        private val downloadInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
        /** v6.0 S6-11: 내려받기 전 최소 여유 공간(APK 크기 + 이 값) */
        private const val SAVE_MARGIN_BYTES = 20L * 1024 * 1024
    }

    data class Check(val ok: Boolean, val remote: ReleaseInfo?, val message: String)

    data class Download(val ok: Boolean, val file: File?, val message: String, val sha256: String = "")

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var cached: ReleaseInfo? = null
    @Volatile private var cachedAt = 0L

    val localVersionCode: Int get() = BuildConfig.VERSION_CODE
    val localVersionName: String get() = BuildConfig.VERSION_NAME

    private val updateDir: File
        get() = File(context.filesDir, "updates").apply { if (!exists()) mkdirs() }

    fun apkFile(assetName: String): File = File(updateDir, assetName)

    private fun markerFile(assetName: String): File = File(updateDir, "$assetName.version")

    // ── 릴리스 확인 ───────────────────────────────────────────────────

    /** 캐시(10분)를 쓰지 않고 확인할 때는 force = true */
    fun cachedRelease(): ReleaseInfo? {
        val value = cached
        return if (value != null && System.currentTimeMillis() - cachedAt < RELEASE_TTL_MS) value else null
    }

    fun fetchReleaseBlocking(force: Boolean = false): ReleaseInfo? {
        if (!force) cachedRelease()?.let { return it }
        return try {
            val bytes = httpGetBytes(RELEASE_API, "application/vnd.github+json", JSON_LIMIT)
            val json = String(bytes, Charsets.UTF_8)
            val info = ReleaseManifest.parseReleaseJson(json)
            if (info == null) {
                Log.w(TAG, "릴리스 응답을 해석하지 못했습니다: ${json.take(120)}")
            } else {
                cached = info
                cachedAt = System.currentTimeMillis()
            }
            info
        } catch (e: Exception) {
            Log.w(TAG, "릴리스 확인 실패: ${e.message}")
            cached
        }
    }

    /** 화면·서비스에서 쓰는 비동기 확인 — 결과는 메인 스레드로 돌려준다. */
    fun checkAsync(force: Boolean = true, done: (Check) -> Unit) {
        Thread {
            val remote = fetchReleaseBlocking(force)
            val result = when {
                remote == null -> Check(false, null, "업데이트 정보를 확인하지 못했습니다 (네트워크·릴리스 확인)")
                else -> Check(true, remote, "확인 완료")
            }
            main.post { done(result) }
        }.start()
    }

    /** 폰 상태 문구 — `최신 버전 사용 중 (v2.21)` / `새 버전 있음 (v2.22) → 지금 업데이트` */
    fun statusText(remote: ReleaseInfo?): String =
        UpdatePolicy.phoneStatusText(localVersionCode, localVersionName, remote)

    // ── 내려받기 ──────────────────────────────────────────────────────

    /** 이미 받아 둔, 같은 버전의 APK 가 있으면 그 파일 */
    fun cachedApk(assetName: String, versionCode: Int): File? {
        val file = apkFile(assetName)
        if (!file.exists() || file.length() <= 0L) return null
        val marker = markerFile(assetName)
        val marked = if (marker.exists()) marker.readText().trim().toIntOrNull() ?: 0 else 0
        if (marked != versionCode) return null
        return file
    }

    fun downloadAsync(
        assetName: String,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null,
        /** v5.0: false 면 새 내려받기를 막고 이미 받아 둔 APK 만 돌려준다(자동 펌업 경로용). */
        allowNetworkDownload: Boolean = true,
        done: (Download) -> Unit
    ) {
        Thread {
            val result = downloadBlocking(assetName, onProgress, allowNetworkDownload)
            main.post { done(result) }
        }.start()
    }

    /**
     * APK 내려받기 — 해시 확인까지 끝나야 성공이다.
     * 이미 같은 버전을 받아 두었으면 네트워크를 쓰지 않고 그 파일을 돌려준다.
     * v5.0: [allowNetworkDownload] 가 false 면 새 내려받기를 하지 않는다(이미 받아 둔 APK 만 허용).
     */
    fun downloadBlocking(
        assetName: String,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null,
        allowNetworkDownload: Boolean = true
    ): Download {
        if (!downloadInFlight.compareAndSet(false, true)) {
            return Download(false, null, "이미 업데이트를 내려받는 중입니다")
        }
        try {
            return downloadBlockingInner(assetName, onProgress, allowNetworkDownload)
        } finally {
            downloadInFlight.set(false)
        }
    }

    private fun downloadBlockingInner(
        assetName: String,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null,
        allowNetworkDownload: Boolean = true
    ): Download {
        val release = fetchReleaseBlocking() ?: return Download(false, null, "릴리스 정보를 확인하지 못했습니다")
        val versionCode = release.versionCode
        if (versionCode <= 0) return Download(false, null, "릴리스에 VERSION_CODE 가 없습니다")
        val asset = release.asset(assetName) ?: return Download(false, null, "릴리스에 $assetName 이 없습니다")
        if (asset.downloadUrl.isBlank()) return Download(false, null, "$assetName 주소가 없습니다")
        // v5.0: 자동 펌업 경로는 이미 내려받은 APK 만 보낸다 — 새 내려받기는 비밀번호 게이트(수동)만.
        if (!allowNetworkDownload && cachedApk(assetName, versionCode) == null) {
            return Download(false, null, PASSWORD_REQUIRED_MESSAGE)
        }

        val shaUrl = release.sha256Asset?.downloadUrl
        if (shaUrl.isNullOrBlank()) return Download(false, null, "릴리스에 sha256.txt 가 없습니다")
        val expected = try {
            val shaText = String(httpGetBytes(shaUrl, "text/plain", SHA_LIMIT), Charsets.UTF_8)
            ReleaseManifest.sha256For(shaText, assetName)
        } catch (e: Exception) {
            Log.w(TAG, "sha256.txt 를 읽지 못했습니다: ${e.message}")
            null
        }
        if (expected == null) return Download(false, null, "sha256.txt 에 $assetName 해시가 없습니다")

        cachedApk(assetName, versionCode)?.let { file ->
            val actual = try {
                java.io.FileInputStream(file).use { ApkTransfer.sha256Hex(it) }
            } catch (_: Exception) { "" }
            if (ReleaseManifest.sha256Matches(expected, actual)) {
                return Download(true, file, "이미 받아 둔 ${file.name}", expected)
            }
            file.delete()
        }

        // v6.0 S6-11: 저장 공간을 먼저 확인한다(부족하면 실패를 알리고 시작하지 않음)
        run {
            val need = if (asset.size > 0L) asset.size + SAVE_MARGIN_BYTES else 0L
            val usable = try { updateDir.usableSpace } catch (_: Exception) { Long.MAX_VALUE }
            if (need > 0L && usable in 1 until need) {
                return Download(false, null, "저장 공간이 부족합니다 (필요 ${formatMb(need)}, 남음 ${formatMb(usable)})")
            }
        }

        // v6.0 U6-05: 스레드별 임시 파일명 + 단일 실행 가드로 *.part 경합을 막는다
        val tmp = File(updateDir, "$assetName.${java.util.UUID.randomUUID()}.part")
        var written = 0L
        try {
            val total = asset.size
            val digest = MessageDigest.getInstance("SHA-256")
            var connection: HttpURLConnection? = null
            try {
                connection = open(asset.downloadUrl, "application/octet-stream")
                val code = connection.responseCode
                if (code != 200) throw IOException("HTTP $code")
                val declaredTotal = if (total > 0L) total else connection.contentLengthLong
                FileOutputStream(tmp).use { out ->
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var lastReport = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            written += read
                            if (written - lastReport >= 512 * 1024) {
                                lastReport = written
                                onProgress?.invoke(written, declaredTotal)
                            }
                        }
                    }
                }
                onProgress?.invoke(written, if (declaredTotal > 0) declaredTotal else written)
            } finally {
                try { connection?.disconnect() } catch (_: Exception) {}
            }
            if (written <= 0L) return Download(false, null, "내려받은 파일이 비어 있습니다")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!ReleaseManifest.sha256Matches(expected, actual)) {
                tmp.delete()
                return Download(false, null, "SHA-256 이 릴리스와 다릅니다 — 파일을 지웠습니다")
            }
            val target = apkFile(assetName)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            markerFile(assetName).writeText(versionCode.toString())
            Log.i(TAG, "$assetName 내려받기 완료 (${target.length()}B, sha=${actual.take(12)}…)")
            return Download(true, target, "${target.name} 내려받기 완료 (${formatMb(written)})", actual)
        } catch (e: Exception) {
            Log.w(TAG, "내려받기 실패: ${e.message}")
            try { tmp.delete() } catch (_: Exception) {}
            return Download(false, null, e.message ?: "내려받기 실패")
        }
    }

    // ── 설치 ──────────────────────────────────────────────────────────

    /** 안드로이드가 이 앱의 APK 설치를 허용했는가 (Android 8+) */
    fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    /** 출처를 알 수 없는 앱 설치 허용 화면 열기 */
    fun openInstallPermissionSettings() {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .setData(Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "설정 화면을 열지 못했습니다: ${e.message}")
        }
    }

    /** 패키지 설치 화면 열기 — null 이면 성공, 아니면 사용자에게 보여 줄 이유 */
    fun install(file: File, authoritySuffix: String = "fileprovider"): String? {
        if (!file.exists()) return "업데이트 파일이 없습니다"
        if (!canInstallPackages()) return "설정에서 이 앱의 '출처를 알 수 없는 앱 설치'를 허용해 주세요"
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.$authoritySuffix", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            null
        } catch (e: Exception) {
            Log.w(TAG, "설치 화면을 열지 못했습니다: ${e.message}")
            "설치 화면을 열지 못했습니다: ${e.message}"
        }
    }

    // ── HTTP ──────────────────────────────────────────────────────────

    private fun open(url: String, accept: String): HttpURLConnection {
        var current = URL(url)
        var redirects = 0
        while (true) {
            val connection = current.openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "BalniHudMaps/${BuildConfig.VERSION_NAME}")
            connection.setRequestProperty("Accept", accept)
            // 프록시·CDN 이 압축을 걸면 SHA-256 이 어긋나므로 원본 바이트로 받는다.
            connection.setRequestProperty("Accept-Encoding", "identity")
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || ++redirects > 5) throw IOException("리디렉션 오류 ($code)")
                current = URL(current, location)
                continue
            }
            return connection
        }
    }

    private fun httpGetBytes(url: String, accept: String, limit: Int): ByteArray {
        val connection = open(url, accept)
        try {
            val code = connection.responseCode
            if (code != 200) throw IOException("HTTP $code")
            connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (out.size() < limit) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, minOf(read, limit - out.size()))
                }
                return out.toByteArray()
            }
        } finally {
            try { connection.disconnect() } catch (_: Exception) {}
        }
    }

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.KOREA, "%.1fMB", bytes / 1024.0 / 1024.0)
}
