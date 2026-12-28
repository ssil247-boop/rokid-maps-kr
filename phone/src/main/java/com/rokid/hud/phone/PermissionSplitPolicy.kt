package com.rokid.hud.phone

/**
 * v0.86 (PERMISSION-SPLIT-REQUIRED-OPTIONAL-01): **첫 실행 권한을 필수(위치·블루투스)와 선택(마이크·알림)으로 분리**하는 순수 정책.
 *
 * 제3자 감사 P1-3: 예전 [MainActivity.checkPermissionsAndStart] 는 위치·BT 2종·알림·마이크 5종을 한 번에 요청하고
 * **하나라도 거부하면**(`results.all { GRANTED }` 아님) 스트리밍·자동연결·길안내가 전면 차단됐다(사유 안내도 없음).
 *
 * 이제:
 *  - **필수**: `ACCESS_FINE_LOCATION`, (API 31+) `BLUETOOTH_CONNECT`·`BLUETOOTH_SCAN` — 없으면 길안내·안경 연결 불가(사유 안내 + 설정 유도)
 *  - **선택**: `RECORD_AUDIO`(마이크 — 음성 명령·음성 제보), (API 33+) `POST_NOTIFICATIONS`(알림 — 백그라운드 안내 알림)
 *    → 거부해도 스트리밍·자동연결·길안내는 정상 동작하고, 거부 사유만 알려 준다.
 */
object PermissionSplitPolicy {

    const val PERM_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
    const val PERM_BLUETOOTH_CONNECT = "android.permission.BLUETOOTH_CONNECT"
    const val PERM_BLUETOOTH_SCAN = "android.permission.BLUETOOTH_SCAN"
    const val PERM_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    const val PERM_RECORD_AUDIO = "android.permission.RECORD_AUDIO"

    /** 필수 권한 — 위치·블루투스(안드로이드 12/API 31+ 에서는 CONNECT·SCAN 세분화) */
    fun requiredPermissions(sdkInt: Int): List<String> {
        val out = ArrayList<String>(3)
        out.add(PERM_LOCATION)
        if (sdkInt >= 31) {
            out.add(PERM_BLUETOOTH_CONNECT)
            out.add(PERM_BLUETOOTH_SCAN)
        }
        return out
    }

    /** 선택 권한 — 마이크(음성 기능), 알림(API 33+) */
    fun optionalPermissions(sdkInt: Int): List<String> {
        val out = ArrayList<String>(2)
        out.add(PERM_RECORD_AUDIO)
        if (sdkInt >= 33) out.add(PERM_POST_NOTIFICATIONS)
        return out
    }

    /** 필수 권한이 모두 허용됐을 때만 스트리밍·자동연결·길안내를 시작한다 — 선택 권한은 결과와 무관. */
    fun canStartStreaming(requiredResults: List<Boolean>): Boolean =
        requiredResults.isNotEmpty() && requiredResults.all { it }

    /** 필수 권한 거부 안내 문구 — 무엇이 왜 필요하고 거부하면 무엇이 안 되는지. */
    fun requiredDenialMessage(denied: List<String>): String {
        val names = denied.map { humanName(it) }.distinct()
        val what = if (names.isEmpty()) "위치·블루투스" else names.joinToString("·")
        return "$what 권한이 없으면 길안내와 안경 연결을 시작할 수 없습니다.\n" +
            "· 위치: 현재 위치 확인과 경로 안내\n" +
            "· 블루투스: 로키드 안경 연결\n" +
            "설정에서 권한을 허용한 뒤 다시 시도해 주세요."
    }

    /** 선택 권한 거부 안내 문구 — 거부해도 되는 것과, 거부 시 못 쓰는 기능을 알려 준다. */
    fun optionalDenialMessage(denied: List<String>): String {
        val parts = ArrayList<String>(2)
        if (PERM_RECORD_AUDIO in denied) parts.add("마이크 권한이 없어 음성 명령·음성 제보를 쓸 수 없습니다")
        if (PERM_POST_NOTIFICATIONS in denied) parts.add("알림 권한이 없으면 백그라운드 안내 알림이 표시되지 않습니다")
        if (parts.isEmpty()) return ""
        return parts.joinToString("\n") + "\n화면 안내와 길안내는 정상 동작합니다."
    }

    /** 거부했지만 시스템이 다시 묻지 않는 상태(설정에서만 허용 가능)인지 — 설정 이동 버튼을 함께 보여 준다. */
    fun needsSettingsShortcut(denied: List<String>, canShowRationale: Map<String, Boolean>): Boolean =
        denied.any { canShowRationale[it] == false }

    /** 권한 이름 → 사람이 읽는 이름 */
    fun humanName(permission: String): String = when (permission) {
        PERM_LOCATION -> "위치"
        PERM_BLUETOOTH_CONNECT, PERM_BLUETOOTH_SCAN -> "블루투스"
        PERM_POST_NOTIFICATIONS -> "알림"
        PERM_RECORD_AUDIO -> "마이크"
        else -> permission.substringAfterLast('.')
    }

    /** 필수 권한 결과(권한·허용 여부)에서 거부된 필수 권한 목록. */
    fun deniedRequired(requested: List<String>, results: List<Boolean>): List<String> =
        requested.filterIndexed { i, perm -> perm in requiredPermissionsFor(perm) && results.getOrElse(i) { false } != true }

    private fun requiredPermissionsFor(perm: String): Set<String> = setOf(PERM_LOCATION, PERM_BLUETOOTH_CONNECT, PERM_BLUETOOTH_SCAN)
}
