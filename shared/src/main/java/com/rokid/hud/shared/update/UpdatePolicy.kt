package com.rokid.hud.shared.update

/**
 * v2.21 — 「업데이트 확인 · 자동 펌업」의 판단 규칙을 한곳에 모은 순수 함수들.
 *
 * 폰 앱 화면(버튼·상태 문구), 전경 서비스(안경 자동 펌업 여부), 단위 테스트가 같은 규칙을 쓴다.
 * 안경 앱 버전은 안경이 접속할 때 `version_info` 로 알려 준다. version_info 가 없는 예전 안경 앱(v2.20 이하)은
 * [UNKNOWN_VERSION_CODE] 로 보고, 한 번만 펌업을 시도한다(같은 버전을 다시 밀지 않음).
 */
object UpdatePolicy {

    /** 안경이 버전을 알려 주지 않았을 때 (v2.20 이하 안경 앱) */
    const val UNKNOWN_VERSION_CODE = -1

    /** 원격 버전이 현재보다 높은가 — 원격을 모르면(0/null) false */
    fun isNewer(remoteVersionCode: Int?, localVersionCode: Int): Boolean =
        remoteVersionCode != null && remoteVersionCode > 0 && remoteVersionCode > localVersionCode

    /** 폰 화면 상태 문구 — `최신 버전 사용 중 (v2.21)` / `새 버전 있음 (v2.22) → 지금 업데이트` */
    fun phoneStatusText(
        localVersionCode: Int,
        localVersionName: String,
        remote: ReleaseInfo?
    ): String = when {
        remote == null || remote.versionCode <= 0 -> "업데이트 정보를 확인하지 못했습니다"
        isNewer(remote.versionCode, localVersionCode) -> "새 버전 있음 (${remote.displayVersion()}) → 지금 업데이트"
        else -> "최신 버전 사용 중 (v$localVersionName)"
    }

    /** 새 버전이 있을 때만 보이는 배너 문구 (없으면 빈 문자열) */
    fun bannerText(localVersionCode: Int, remote: ReleaseInfo?): String =
        if (remote != null && isNewer(remote.versionCode, localVersionCode)) {
            "새 버전 ${remote.displayVersion()} 있음 · 지금 업데이트"
        } else {
            ""
        }

    /** 안경이 알려 준 버전 표기 — `안경 v2.21` / `안경 버전 미확인` */
    fun glassesVersionText(versionCode: Int?, versionName: String = ""): String = when {
        versionCode == null || versionCode <= 0 -> "안경 버전 미확인"
        versionName.isNotBlank() -> "안경 v$versionName"
        else -> "안경 v$versionCode"
    }

    /**
     * 안경에 새 APK 를 밀어야 하는가.
     *
     * - 안경이 연결돼 있고, `연결 시 안경 자동 펌업` 이 켜져 있어야 한다.
     * - 원격 버전을 알아야 한다(릴리스 노트의 `VERSION_CODE`).
     * - 안경 버전이 원격보다 낮아야 한다. 안경 버전을 모르면(v2.20 이하) 낮은 것으로 본다.
     * - 같은 원격 버전을 이미 성공적으로 밀었으면 다시 밀지 않는다(연결할 때마다 반복 방지).
     */
    fun shouldPushGlasses(
        glassesVersionCode: Int?,
        remoteVersionCode: Int?,
        autoPushEnabled: Boolean,
        glassesConnected: Boolean,
        alreadyPushedVersionCode: Int = 0
    ): Boolean {
        if (!autoPushEnabled || !glassesConnected) return false
        val remote = remoteVersionCode ?: return false
        if (remote <= 0) return false
        if (alreadyPushedVersionCode >= remote) return false
        val glasses = glassesVersionCode ?: UNKNOWN_VERSION_CODE
        return glasses < remote
    }

    /** 안경 HUD·폰 상태줄에 쓰는 전송 진행 문구 — `안경 전송 중 45%...` */
    fun transferProgressText(sentChunks: Int, totalChunks: Int): String =
        "안경 전송 중 ${ApkTransfer.progressPercent(sentChunks, totalChunks)}%..."

    fun transferDoneText(versionName: String = ""): String {
        val v = if (versionName.isBlank()) "" else " ($versionName)"
        return "안경 앱 전송 완료$v — 안경 화면에서 설치를 확인하세요"
    }

    fun transferFailedText(reason: String): String =
        "안경 전송 실패${if (reason.isBlank()) "" else ": $reason"}"

    /** 내려받기 진행률 문구 — `새 버전 내려받는 중 45%...` */
    fun downloadProgressText(sentBytes: Long, totalBytes: Long): String {
        val pct = if (totalBytes <= 0L) 0 else ((sentBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
        return "새 버전 내려받는 중 $pct%..."
    }
}
