package com.rokid.hud.shared.update

import org.json.JSONObject

/**
 * v2.21 — GitHub Release `apk-latest` 한 건을 앱이 읽을 수 있는 형태로 담는다.
 *
 * 릴리스 노트(본문)에 사람이 읽는 설명과 함께 아래 두 줄을 넣어 두면 앱이 버전을 확실히 비교한다.
 * ```
 * VERSION_CODE=23
 * VERSION_NAME=2.21
 * ```
 * 자산(asset) 이름은 고정이다 — `rokid-hud-maps-phone-debug.apk`, `rokid-hud-maps-glasses-debug.apk`, `sha256.txt`.
 */
data class ReleaseAsset(
    val name: String,
    val size: Long = 0L,
    val updatedAt: String = "",
    val downloadUrl: String = ""
)

data class ReleaseInfo(
    val tagName: String = "",
    val versionCode: Int = 0,
    val versionName: String = "",
    val title: String = "",
    val notes: String = "",
    val publishedAt: String = "",
    val assets: List<ReleaseAsset> = emptyList()
) {
    /** 자산 이름으로 찾기 (없으면 null) */
    fun asset(name: String): ReleaseAsset? = assets.firstOrNull { it.name == name }

    val phoneApk: ReleaseAsset? get() = asset(PHONE_ASSET)
    val glassesApk: ReleaseAsset? get() = asset(GLASSES_ASSET)
    val sha256Asset: ReleaseAsset? get() = asset(SHA_ASSET)

    /** `v2.21` 처럼 보여 줄 이름 (없으면 태그 → versionCode 순) */
    fun displayVersion(): String = when {
        versionName.isNotBlank() -> "v$versionName"
        versionCode > 0 -> "v$versionCode"
        tagName.isNotBlank() -> tagName
        else -> "?"
    }

    companion object {
        const val PHONE_ASSET = "rokid-hud-maps-phone-debug.apk"
        const val GLASSES_ASSET = "rokid-hud-maps-glasses-debug.apk"
        const val SHA_ASSET = "sha256.txt"
    }
}

/**
 * GitHub API 응답(JSON)과 `sha256.txt`, 릴리스 노트 본문을 파싱한다.
 *
 * 순수 Kotlin(org.json 만 사용)이라 폰·안경·JVM 단위 테스트가 같은 코드를 쓴다.
 */
object ReleaseManifest {

    private val VERSION_CODE_LINE = Regex("""VERSION_CODE\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val VERSION_NAME_LINE = Regex("""VERSION_NAME\s*=\s*([0-9]+(?:\.[0-9]+)*)""", RegexOption.IGNORE_CASE)

    /**
     * `GET /repos/{owner}/{repo}/releases/tags/apk-latest` 응답 본문을 [ReleaseInfo] 로 바꾼다.
     * JSON 이 아니거나 필요한 값이 없으면 null.
     */
    fun parseReleaseJson(json: String): ReleaseInfo? {
        val obj = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        // GitHub 오류 응답({"message": "Not Found"})은 릴리스로 보지 않는다.
        if (!obj.has("assets") && !obj.has("tag_name")) return null
        val body = obj.optString("body", "")
        val assetsJson = obj.optJSONArray("assets")
        val assets = ArrayList<ReleaseAsset>()
        if (assetsJson != null) {
            for (i in 0 until assetsJson.length()) {
                val a = assetsJson.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                if (name.isBlank()) continue
                assets.add(
                    ReleaseAsset(
                        name = name,
                        size = a.optLong("size", 0L),
                        updatedAt = a.optString("updated_at", ""),
                        downloadUrl = a.optString("browser_download_url", "")
                    )
                )
            }
        }
        return ReleaseInfo(
            tagName = obj.optString("tag_name", ""),
            versionCode = versionCodeOf(body),
            versionName = versionNameOf(body),
            title = obj.optString("name", ""),
            notes = body,
            publishedAt = obj.optString("published_at", ""),
            assets = assets
        )
    }

    /** 릴리스 노트에서 `VERSION_CODE=23` 을 찾는다. 없으면 0 (비교 불가). */
    fun versionCodeOf(notes: String): Int =
        VERSION_CODE_LINE.find(notes)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    /** 릴리스 노트에서 `VERSION_NAME=2.21` 을 찾는다. 없으면 빈 문자열. */
    fun versionNameOf(notes: String): String =
        VERSION_NAME_LINE.find(notes)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    /**
     * `sha256.txt` — `sha256sum` 형식(`<64자리 hex>  <파일명>`, 두 칸 또는 `*파일명`).
     * 주석(`#`)·빈 줄은 건너뛴다. 잘못된 줄도 버린다.
     */
    fun parseSha256(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size < 2) continue
            val hash = parts[0].lowercase()
            if (hash.length != 64 || !hash.all { it in "0123456789abcdef" }) continue
            val name = parts[1].trim().removePrefix("*").substringAfterLast('/')
            if (name.isBlank()) continue
            out[name] = hash
        }
        return out
    }

    /** `sha256.txt` 본문에서 특정 자산의 해시만 */
    fun sha256For(text: String, assetName: String): String? = parseSha256(text)[assetName]

    /** 해시 비교 — 대소문자·공백을 무시하고, 둘 중 하나라도 비면 false */
    fun sha256Matches(expected: String?, actual: String?): Boolean {
        val e = expected?.trim()?.lowercase().orEmpty()
        val a = actual?.trim()?.lowercase().orEmpty()
        return e.length == 64 && e == a
    }
}
