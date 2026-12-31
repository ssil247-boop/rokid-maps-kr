package com.rokid.hud.shared.guide

/**
 * v0.92 (#1 BT-GLASSES-PRIORITY-OVER-CAR-01): **차량 블루투스(HFP/A2DP) 연결 시 폰↔안경 연동 우선 정책** — 순수 Kotlin.
 *
 * 발니님 제보(2026-12-31 06:13): `"안경앱과 폰앱등 실행하며 차량 탑승시 블루투스 차량과 폰앱 연결되었음
 *  - 폰앱과 안경앱 연동실행중에는 블루투스도 폰과 안경앱 연결 우선할것"`.
 *
 * 두 층을 분리한다(OS 한계를 정직하게 분리 — 지어내지 않는다):
 *  1. **데이터 링크(SPP)**: 차량 BT 연결/해제 이벤트가 와도 폰↔안경 전용 SPP(`v6.4.2` UUID) 세션과
 *     캐시 경로·안내는 끊지 않는다. 오히려 그 순간 캐시 상태를 다시 보내(resend) 안경 화면을 맞춘다.
 *  2. **음성 라우팅**: 안경 연동 중 · 안경 오디오 우선 설정 ON 이면 안경 A2DP(없으면 안경 SCO)를 우선한다.
 *     단, Android OS 정책상 차량 HFP(SCO) 통화·전화 오디오는 OS 가 차량으로 강제 전환하는 구간이 있어
 *     그 한계는 [osMayForceCarSco] 로 분리해 표시한다(우리가 보장하는 것은 미디어·길안내 라우팅 선호).
 *
 * 안경 연동이 없거나 OFF 면 기존처럼 차량 BT → 폰 스피커 순으로 폴백한다.
 */
object BtGlassesPriorityPolicy {

    /** 설정 기본값 — 안경 연동 중이면 안경 오디오 우선 */
    const val DEFAULT_GLASSES_PRIORITY = true
    /** SharedPreferences(`rokid_glasses`) 키 */
    const val PREF_GLASSES_PRIORITY = "glasses_audio_priority"

    /** 음성 출력 경로 결정 */
    enum class Route { GLASSES_A2DP, GLASSES_SCO, CAR_BT, PHONE_SPEAKER }

    /** 차량 BT 연결 상태 변화로 보는 방송 액션인가 — `ACTION_ACL_CONNECTED` · `ACTION_CONNECTION_STATE_CHANGED` 류. */
    fun isCarBtEvent(action: String?): Boolean {
        val a = action?.trim().orEmpty()
        if (a.isEmpty()) return false
        return a == android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED ||
            a == android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED ||
            a == android.bluetooth.BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED ||
            a == android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED ||
            a == android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED
    }

    /** 차량 쪽 연결이 새로 붙었는가(연결됨 상태값). */
    fun isConnectedState(state: Int): Boolean =
        state == android.bluetooth.BluetoothAdapter.STATE_CONNECTED ||
            state == android.bluetooth.BluetoothProfile.STATE_CONNECTED

    /** SPP 데이터 링크를 지켜야 하는가 — 안경 세션이 살아 있으면 차량 BT 이벤트로 끊지 않는다. */
    fun shouldProtectSpp(glassesLinked: Boolean): Boolean = glassesLinked

    /** 차량 BT 이벤트 때 캐시 상태(경로·안내)를 안경으로 다시 보내야 하는가. */
    fun shouldResendCachedState(glassesLinked: Boolean): Boolean = glassesLinked

    /**
     * 음성 출력 경로 우선순위.
     *
     * @param glassesLinked 폰↔안경 SPP 연동 중인가
     * @param preferGlasses 안경 오디오 우선 설정 ON 인가
     * @param glassesA2dp 안경 A2DP 가 연결돼 있는가
     * @param glassesSco 안경 SCO 가 연결돼 있는가
     * @param carBtConnected 차량 BT(HFP/A2DP)가 붙어 있는가
     */
    fun audioRoute(
        glassesLinked: Boolean,
        preferGlasses: Boolean,
        glassesA2dp: Boolean,
        glassesSco: Boolean,
        carBtConnected: Boolean
    ): Route = when {
        glassesLinked && preferGlasses && glassesA2dp -> Route.GLASSES_A2DP
        glassesLinked && preferGlasses && glassesSco -> Route.GLASSES_SCO
        carBtConnected -> Route.CAR_BT
        glassesLinked && glassesA2dp -> Route.GLASSES_A2DP
        else -> Route.PHONE_SPEAKER
    }

    /**
     * 안경 우선 중 차량 BT 연결 때 안경 A2DP 로 다시 붙일 대상인가 —
     * 안경 A2DP 가 지금 붙어 있으면 유지, 끊겼으면 재연결 시도.
     */
    fun shouldKeepGlassesAudio(glassesLinked: Boolean, preferGlasses: Boolean): Boolean =
        glassesLinked && preferGlasses

    /**
     * OS(HFP/SCO 통화) 강제 전환 구간 — 차량 HFP 가 붙어 통화가 시작되면 OS 가 차량 오디오로 보낼 수 있다.
     * 이 앱이 보장하는 것은 **미디어·길안내(TTS) 라우팅의 안경 우선**이고, 통화 오디오는 OS 정책을 따른다(한계).
     */
    fun osMayForceCarSco(carBtConnected: Boolean, inCall: Boolean): Boolean = carBtConnected && inCall

    /** 설정 문구 — 설정 화면·진단 라인에 쓰는 짧은 설명. */
    fun settingLabel(preferGlasses: Boolean): String =
        if (preferGlasses) "안경 오디오 우선 (차량 BT 연결 시에도 안경 연결 유지·안내음성 안경 우선)"
        else "기본 (차량 BT 우선)"

    /** 진단 한 줄 — 로그용(개인정보 없음). */
    fun diagnosticsLine(
        glassesLinked: Boolean,
        preferGlasses: Boolean,
        glassesA2dp: Boolean,
        glassesSco: Boolean,
        carBtConnected: Boolean
    ): String {
        val r = audioRoute(glassesLinked, preferGlasses, glassesA2dp, glassesSco, carBtConnected)
        return "glasses=${if (glassesLinked) 1 else 0} prefer=$preferGlasses carBt=$carBtConnected " +
            "gA2dp=$glassesA2dp gSco=$glassesSco route=$r"
    }
}
