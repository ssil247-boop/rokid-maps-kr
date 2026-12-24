package com.rokid.hud.glasses

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Base64
import android.util.Log
import com.rokid.hud.shared.guide.SppLinkPolicy
import com.rokid.hud.shared.protocol.*
import com.rokid.hud.shared.update.ApkTransfer
import com.rokid.hud.shared.update.ReleaseManifest
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID

class BluetoothClient(
    private val context: Context,
    private val onStateUpdate: (HudState) -> Unit,
    private val onWifiCreds: ((String, String, Boolean) -> Unit)? = null,
    /** v2.21: 안경 앱 versionCode/versionName — 접속할 때 `version_info` 로 폰에 알린다(자동 펌업 판단). */
    private val appVersionCode: Int = 0,
    private val appVersionName: String = ""
) {
    companion object {
        private const val TAG = "HudBtClient"
        /** v6.4.2: 전용 SPP UUID — 공용 00001101 충돌 제거(shared 상수 BALNI_NAV_UUID) */
        private val SPP_UUID: UUID = ProtocolConstants.BALNI_NAV_UUID
        /** v6.4.2: 구버전(≤v6.4.1) 폰 호환용 공용 SPP UUID — 전용 UUID 실패 때만 시도 */
        private val LEGACY_SPP_UUID: UUID = ProtocolConstants.LEGACY_SPP_UUID
        private const val RECONNECT_DELAY_MS = 3000L
        /** v6.4.1: 소켓 connect 뒤 폰의 유효 JSON 1줄을 기다리는 제한 시간 (handshake 정책 상수와 동일) */
        private const val HANDSHAKE_TIMEOUT_MS = com.rokid.hud.shared.guide.BtHandshakePolicy.TIMEOUT_MS
        /** v6.4.1: 리더 스레드 종료 표시(큐에 넣는 센티널) */
        private const val EOF_SENTINEL = "\u0000EOF"
        /** 안경 탭으로 시작한 음성 명령 세션을 자동 정리 대상에서 보호하는 시간 */
        private const val USER_VOICE_HOLD_MS = 90_000L
        /** v2.21: 폰이 밀어 준 안경 앱 APK 파일 이름(캐시) */
        private const val UPDATE_FILE_NAME = "glasses_update.apk"
    }

    /** v6.4.1: 핸드셰이크까지 통과한 소켓 · 라벨 · 리더 스레드 · 핸드셰이크 중 받은 줄 */
    private class HandshakenSocket(
        val socket: BluetoothSocket,
        val label: String,
        val reader: LineReaderThread,
        val pendingLines: List<String>
    )

    /** v6.4.1: 소켓 입력을 한 줄씩 큐에 넣는 리더 — 핸드셰이크 때 시간 제한 poll 을 쓰기 위해 분리했다. */
    private class LineReaderThread(private val socket: BluetoothSocket) : Thread("hud-bt-reader") {
        val lines = java.util.concurrent.LinkedBlockingQueue<String>()
        @Volatile var finished = false
        @Volatile var stopRequested = false

        override fun run() {
            try {
                val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
                while (!stopRequested) {
                    val line = reader.readLine() ?: break
                    lines.put(line)
                }
            } catch (_: Exception) {
            } finally {
                finished = true
                try { lines.offer(EOF_SENTINEL) } catch (_: Exception) {}
            }
        }

        fun stopReading() {
            stopRequested = true
            try { interrupt() } catch (_: Exception) {}
        }
    }

    @Volatile private var running = false
    @Volatile private var currentState = HudState()
    @Volatile private var btConnected = false
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var writer: BufferedWriter? = null
    /** 사용자가 안경을 탭해 연 음성 명령 세션의 시각 (0 = 없음) — 내비 중 탭 명령을 Route/Step 이 덮어 지우지 않게 한다. */
    @Volatile private var userVoiceAtMs = 0L
    var onTileReceived: ((id: String, data: String?) -> Unit)? = null
    var onApkReceived: ((File) -> Unit)? = null
    /** v2.21: APK 수신 실패(크기·SHA-256 불일치 등) — 로그·화면 안내용 */
    var onApkFailed: ((String) -> Unit)? = null
    /** v2.21: APK 수신 진행(받은 조각, 전체 조각) */
    var onApkProgress: ((Int, Int) -> Unit)? = null
    /** v6.1 N-20: 폰과의 BT SPP 연결이 끊겼을 때 — 대기 중 타일(pending)을 비우는 데 쓴다. */
    var onDisconnected: (() -> Unit)? = null

    private var apkOutputStream: FileOutputStream? = null
    private var apkFile: File? = null
    /** v2.21: 받는 중인 APK 정보 — apk_start 에서 받은 크기·조각 수·SHA-256 */
    private var apkExpectedSize: Long = 0L
    private var apkExpectedChunks: Int = 0
    private var apkExpectedSha: String = ""
    private var apkReceivedChunks: Int = 0
    /** v6.0 U6-02: 조각 index 가 연속되지 않으면 이유를 기록하고 검증 단계에서 실패로 처리한다. */
    private var apkIndexError: String = ""

    fun start() {
        if (running) return
        running = true
        Thread { connectLoop() }.start()
    }

    fun stop() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
    }

    fun getCurrentState(): HudState = currentState

    @SuppressLint("MissingPermission")
    private fun connectLoop() {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = btManager.adapter
        if (adapter == null) {
            Log.e(TAG, "Bluetooth not available")
            return
        }

        while (running) {
            adapter.cancelDiscovery()

            val devices = getBondedDevices(adapter)
            if (devices.isEmpty()) {
                Log.w(TAG, "No bonded devices found, retrying in ${RECONNECT_DELAY_MS}ms")
                Thread.sleep(RECONNECT_DELAY_MS)
                continue
            }

            var connected = false
            for (device in devices) {
                if (!running) break
                val name = try { device.name } catch (_: Exception) { "?" }
                Log.i(TAG, "Trying $name (${device.address})")

                val link = tryConnect(device)
                if (link != null) {
                    val s = link.socket
                    socket = s
                    writer = BufferedWriter(OutputStreamWriter(s.outputStream, Charsets.UTF_8))
                    Log.i(TAG, "Connected to $name (${device.address}) via ${link.label} — handshake OK")
                    connected = true
                    btConnected = true
                    currentState = currentState.copy(btConnected = true, btHandshakeFailed = false)
                    onStateUpdate(currentState)
                    // v2.21: 접속하면 내 앱 버전을 먼저 알려 폰이 안경 펌업 여부를 판단하게 한다.
                    sendVersionInfo()
                    try {
                        readFromLines(link)
                    } catch (_: Exception) {}
                    link.reader.stopReading()
                    try { s.close() } catch (_: Exception) {}
                    writer = null
                    socket = null
                    btConnected = false
                    currentState = currentState.copy(btConnected = false)
                    onStateUpdate(currentState)
                    // v6.1 N-20: 끊김 시 대기 중 타일을 비워 재연결 후 즉시 재요청되게 한다
                    try { onDisconnected?.invoke() } catch (_: Exception) {}
                    Log.i(TAG, "Disconnected from $name")
                } else {
                    // v6.4.2: 각 기기 연결 실패 이유를 명확히 남긴다(전용UUID→공용UUID→channel1 모두 실패).
                    Log.w(TAG, "기기 연결 실패: $name (${device.address}) — 모든 UUID·channel 1 시도 실패(${lastFailureReason})")
                }
            }

            if (!connected) {
                Log.i(TAG, "No device accepted connection, retrying in ${RECONNECT_DELAY_MS}ms")
            }

            if (running) Thread.sleep(RECONNECT_DELAY_MS)
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBondedDevices(adapter: BluetoothAdapter): List<BluetoothDevice> {
        val bonded = adapter.bondedDevices?.toList() ?: emptyList()
        Log.i(TAG, "Found ${bonded.size} bonded device(s)")
        val infos = bonded.map { d ->
            val name = try { d.name } catch (_: Exception) { "" }
            val cls = try { d.bluetoothClass?.majorDeviceClass ?: -1 } catch (_: Exception) { -1 }
            SppLinkPolicy.BondedDeviceInfo(name, cls)
        }
        for ((i, d) in bonded.withIndex()) {
            Log.d(TAG, "  Bonded: ${infos[i].name} (${d.address}) class=${infos[i].majorClass}")
        }
        // v6.4.2: 이름에 Rokid/로키드가 들어간 기기는 건너뛰고 폰(majorDeviceClass 0x200)을 먼저 시도한다.
        val order = SppLinkPolicy.orderBondedDevices(infos)
        for (i in bonded.indices) {
            if (i !in order) Log.i(TAG, "  건너뜀(로키드 이름 기기 — 폰 우선 시도): ${infos[i].name} (${bonded[i].address})")
        }
        return order.map { bonded[it] }
    }

    /** v6.4.2: 마지막으로 실패한 연결 이유(기기별 로그용) */
    @Volatile private var lastFailureReason: String = ""

    @SuppressLint("MissingPermission")
    private fun tryConnect(device: BluetoothDevice): HandshakenSocket? {
        // v6.4.2: 전용 UUID(BALNI_NAV_UUID) secure → insecure → 구버전 공용 00001101 secure → insecure
        //   → channel 1 fallback 순서. 모든 시도는 3초 핸드셰이크(hello_ack 등 유효 JSON 1줄)를 통과해야 한다.
        val methods = listOf<Pair<String, () -> BluetoothSocket>>(
            "전용UUID secure" to { device.createRfcommSocketToServiceRecord(SPP_UUID) },
            "전용UUID insecure" to { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
            "공용UUID secure" to { device.createRfcommSocketToServiceRecord(LEGACY_SPP_UUID) },
            "공용UUID insecure" to { device.createInsecureRfcommSocketToServiceRecord(LEGACY_SPP_UUID) },
            "channel 1 fallback" to {
                val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                m.invoke(device, 1) as BluetoothSocket
            }
        )
        lastFailureReason = "시도 없음"
        for (i in methods.indices) {
            val label = methods[i].first
            var s: BluetoothSocket? = null
            var reader: LineReaderThread? = null
            try {
                s = methods[i].second()
                s.connect()
                Log.i(TAG, "Connected via $label — waiting for handshake")
                // v6.4.1: connect() 성공만으로는 BT 연결을 확정하지 않는다. 3초 안에 폰이 보낸
                //   유효 JSON 1줄(hello_ack·state·settings·route …)을 받아야만 통과 — 엉뚱한
                //   RFCOMM 채널(1 fallback)에 붙어 0바이트로 '폰 대기 중'이 보이던 가짜 연결을 차단.
                val r = LineReaderThread(s)
                r.isDaemon = true
                r.start()
                reader = r
                val pending = awaitHandshake(r)
                if (pending == null) {
                    lastFailureReason = "$label: ${HANDSHAKE_TIMEOUT_MS}ms 안에 유효 JSON 0줄(무응답) — close"
                    Log.w(TAG, "$label handshake failed (${HANDSHAKE_TIMEOUT_MS}ms 안에 유효 JSON 없음) — closing, next method")
                    r.stopReading()
                    try { s.close() } catch (_: Exception) {}
                    notifyHandshakeFailed()
                    continue
                }
                Log.i(TAG, "$label handshake OK (${pending.size} line) — btConnected=true")
                return HandshakenSocket(s, label, r, pending)
            } catch (e: Exception) {
                lastFailureReason = "$label: ${e.message ?: e.javaClass.simpleName}"
                Log.w(TAG, "$label failed: ${e.message ?: e.javaClass.simpleName}")
                try { reader?.stopReading() } catch (_: Exception) {}
                try { s?.close() } catch (_: Exception) {}
            }
        }
        return null
    }

    /**
     * v6.4.1: 연결 직후 [HANDSHAKE_TIMEOUT_MS] 안에 폰의 유효한 JSON 1줄이 오는지 기다린다.
     * 받으면 그 줄(들)을 돌려주고, 시간 안에 없거나 상대가 닫으면 null.
     */
    private fun awaitHandshake(reader: LineReaderThread): List<String>? {
        val deadline = System.currentTimeMillis() + HANDSHAKE_TIMEOUT_MS
        val buffered = ArrayList<String>()
        while (running) {
            val remain = deadline - System.currentTimeMillis()
            if (remain <= 0L) break
            val line = try {
                reader.lines.poll(remain, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            } ?: break
            if (line == EOF_SENTINEL) break
            if (line.isBlank()) continue
            if (com.rokid.hud.shared.guide.BtHandshakePolicy.acceptsLine(line)) {
                buffered.add(line)
                return buffered
            }
            Log.w(TAG, "handshake: protocol 외 줄 무시 (${line.length}자)")
        }
        return null
    }

    /** v6.4.1: 핸드셰이크 실패를 HUD 에 알린다 — `서버 미응답` 표시 근거 */
    private fun notifyHandshakeFailed() {
        if (currentState.btHandshakeFailed && !currentState.btConnected) return
        currentState = currentState.copy(btConnected = false, btHandshakeFailed = true)
        onStateUpdate(currentState)
    }

    /** v6.4.1: 핸드셰이크 중 받은 줄을 먼저 처리하고, 리더 큐에서 계속 읽는다. */
    private fun readFromLines(link: HandshakenSocket) {
        for (line in link.pendingLines) processMessage(line)
        val reader = link.reader
        while (running) {
            val line = try {
                reader.lines.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            }
            if (line == null) {
                if (reader.finished) break
                continue
            }
            if (line == EOF_SENTINEL) break
            processMessage(line)
        }
    }

    private fun processMessage(line: String) {
        when (val parsed = ProtocolCodec.decode(line)) {
            is ParsedMessage.State -> {
                currentState = currentState.copy(
                    latitude = parsed.msg.latitude,
                    longitude = parsed.msg.longitude,
                    bearing = parsed.msg.bearing,
                    speed = parsed.msg.speed,
                    accuracy = parsed.msg.accuracy,
                    speedLimitKmh = parsed.msg.speedLimitKmh,
                    distToNextStep = parsed.msg.distToNextStep,
                    overSpeed = parsed.msg.overSpeed,
                    transitStopInfo = parsed.msg.transitStopInfo,
                    travelMode = parsed.msg.travelMode.ifBlank { currentState.travelMode },
                    gpsQuality = parsed.msg.gpsQuality.ifBlank { currentState.gpsQuality },
                    cameraDistM = parsed.msg.cameraDistM,
                    cameraLimitKmh = parsed.msg.cameraLimitKmh,
                    cameraIsMobile = parsed.msg.cameraIsMobile,
                    sectionRemainingM = parsed.msg.sectionRemainingM,
                    sectionAvgKmh = parsed.msg.sectionAvgKmh,
                    schoolZoneDistM = parsed.msg.schoolZoneDistM,
                    schoolZoneName = parsed.msg.schoolZoneName,
                    inSchoolZone = parsed.msg.inSchoolZone,
                    turnLat = parsed.msg.turnLat,
                    turnLng = parsed.msg.turnLng,
                    // v2.27: 고속도로 구분·도로명 — 일반도로(빈 값)는 기본값 유지
                    roadClass = parsed.msg.roadClass.ifBlank { currentState.roadClass },
                    roadName = parsed.msg.roadName,
                    // v2.28: 차선 박스·지하차도·고속도로 진입 — 구간을 벗어나면 빈 값으로 지운다.
                    laneTurns = parsed.msg.laneTurns,
                    lanePublic = parsed.msg.lanePublic,
                    viaPoints = parsed.msg.viaPoints,
                    underpass = parsed.msg.underpass,
                    underpassName = parsed.msg.underpassName,
                    highwayEntry = parsed.msg.highwayEntry,
                    // v4.6: 고가·터널·진출·합류 구조물 예고
                    structureKind = parsed.msg.structureKind,
                    structureName = parsed.msg.structureName,
                    // v3.0: 도착까지 남은 예상 시간(분) — 하단 3분할 HUD 도착 예정 시각
                    etaMinutes = parsed.msg.etaMinutes,
                    // v3.2: 다다음 회전 예고 — 가까운 연속 회전(≤400m)이 없으면 빈 문자열·-1
                    nextTurnManeuver = parsed.msg.nextTurnManeuver,
                    nextTurnDistM = parsed.msg.nextTurnDistM,
                    nextTurnCaution = parsed.msg.nextTurnCaution,
                    // v0.69 (6)(8): 현재 위치/도로명 표시 · 출발/도착 상세와 건물 외곽선
                    locationLabel = parsed.msg.locationLabel,
                    originDetail = parsed.msg.originDetail,
                    destDetail = parsed.msg.destDetail,
                    // v0.70 (opt P1-4): 폰이 외곽선을 첫 2건 State 에만 싣는다 — 빈 값이면 직전 외곽선 유지(안내 중), 안내 밖이면 비움
                    originOutline = parsed.msg.originOutline.ifEmpty { if (parsed.msg.guideActive) currentState.originOutline else "" },
                    destOutline = parsed.msg.destOutline.ifEmpty { if (parsed.msg.guideActive) currentState.destOutline else "" },
                    // v0.70 (휴게소-01)
                    restAreaName = parsed.msg.restAreaName,
                    restAreaDistM = parsed.msg.restAreaDistM,
                    restAreaText = parsed.msg.restAreaText,
                    // v0.71 (SIGN-01 / EYE-01): 방면 이정표지판 · 배터리 절약/눈 피로 방지 모드
                    signBoard = parsed.msg.signBoard,
                    eyeMode = parsed.msg.eyeMode,
                    eyeBadge = parsed.msg.eyeBadge,
                    // v3.5: 하단 3분할 왼쪽 아이콘 모드·대중교통 실시간 도착 HUD 한 줄
                    iconMode = parsed.msg.iconMode,
                    transitArrivalText = parsed.msg.transitArrivalText,
                    // v3.9: 전방 톨게이트(차종별 요금) · 도로표지판/위험구간 · 주차장/건물 내 상태
                    tollName = parsed.msg.tollName,
                    tollFareWon = parsed.msg.tollFareWon,
                    tollDistM = parsed.msg.tollDistM,
                    roadSignKind = parsed.msg.roadSignKind,
                    roadSignText = parsed.msg.roadSignText,
                    roadSignDistM = parsed.msg.roadSignDistM,
                    indoorParking = parsed.msg.indoorParking,
                    destName = parsed.msg.destName,
                    remainingDestDistM = parsed.msg.remainingDestDistM,
                    walkArActive = parsed.msg.walkArActive,
                    walkArRelativeBearing = parsed.msg.walkArRelativeBearing,
                    // v4.0: 차량 중앙 AR 안내 — 모드·차선변경 방향·상대 각도·카메라 보조 보정
                    driveArActive = parsed.msg.driveArActive,
                    driveArMode = parsed.msg.driveArMode,
                    driveArLaneDir = parsed.msg.driveArLaneDir,
                    driveArRelativeBearing = parsed.msg.driveArRelativeBearing,
                    cameraAssistOffsetDeg = parsed.msg.cameraAssistOffsetDeg,
                    // v4.1: 교차로 통과 후 카메라가 추정한 차선폭 비율·차로 중심 오프셋
                    laneWidthScale = parsed.msg.laneWidthScale,
                    laneCenterOffset = parsed.msg.laneCenterOffset,
                    // v4.2: AR 애니메이션(스르륵) 스위치(기본 true)
                    arAnimationEnabled = parsed.msg.arAnimationEnabled,
                    // v4.3: 필요할 때만 차량 AR 켜기 · 카메라 보조 AR 스위치(기본 false)
                    arTurnOnlyEnabled = parsed.msg.arTurnOnlyEnabled,
                    cameraAssistEnabled = parsed.msg.cameraAssistEnabled,
                    // v5.0: 실시간 신호등 · 자동 확대 강도 · 급커브/사고다발 주의 배지
                    signalState = parsed.msg.signalState,
                    signalRemainSec = parsed.msg.signalRemainSec,
                    signalLabel = parsed.msg.signalLabel,
                    dynamicZoom = parsed.msg.dynamicZoom,
                    cautionKind = parsed.msg.cautionKind,
                    cautionText = parsed.msg.cautionText,
                    cautionDistM = parsed.msg.cautionDistM,
                    v5ExtrasEnabled = parsed.msg.v5ExtrasEnabled,
                    // v5.2: 교차로 안내 방향 · 사용자 도로 알림 · 신호 추정 여부/출처
                    stateManeuver = parsed.msg.stateManeuver,
                    // v6.1 N-03: 탄력 게이트 전 원래 방향(차선 강조·요약 전용)
                    rawManeuver = parsed.msg.rawManeuver,
                    // v5.8: 안경 원터치+음성 AR 방향 수정값
                    arDirectionOverride = parsed.msg.arDirectionOverride,
                    roadAlertKind = parsed.msg.roadAlertKind,
                    roadAlertText = parsed.msg.roadAlertText,
                    roadAlertDistM = parsed.msg.roadAlertDistM,
                    signalEstimated = parsed.msg.signalEstimated,
                    signalSource = parsed.msg.signalSource,
                    // v5.3: 대중교통 승차 안내 · 고속도로·IC/JC 안내 한 줄
                    transitBoardText = parsed.msg.transitBoardText,
                    highwayGuide = parsed.msg.highwayGuide,
                    highwayGuideKind = parsed.msg.highwayGuideKind,
                    highwayGuideSide = parsed.msg.highwayGuideSide,
                    // v5.4: 순정 내비 알림 연동 — 새 폰이 보낸 경우에만 덮어쓰고, 없으면 기본값(꺼짐)
                    mirrorMode = parsed.msg.mirrorMode,
                    mirrorSource = parsed.msg.mirrorSource,
                    mirrorEtaText = parsed.msg.mirrorEtaText,
                    mirrorRemainText = parsed.msg.mirrorRemainText,
                    mirrorLaneHint = parsed.msg.mirrorLaneHint,
                    mirrorLaneCodes = parsed.msg.mirrorLaneCodes,
                    mirrorChipText = parsed.msg.mirrorChipText,
                    mirrorChipKind = parsed.msg.mirrorChipKind,
                    // v5.6: 연동 모드 미니맵 ON/OFF · 교차로/고속도로 분기 상세 박스
                    mirrorMiniMap = parsed.msg.mirrorMiniMap,
                    mirrorBoxKind = parsed.msg.mirrorBoxKind,
                    mirrorBoxVariant = parsed.msg.mirrorBoxVariant,
                    mirrorBoxTitle = parsed.msg.mirrorBoxTitle,
                    mirrorBoxSubtitle = parsed.msg.mirrorBoxSubtitle,
                    mirrorBoxLaneHint = parsed.msg.mirrorBoxLaneHint,
                    mirrorBoxLaneCodes = parsed.msg.mirrorBoxLaneCodes,
                    mirrorBoxDistM = parsed.msg.mirrorBoxDistM,
                    // v5.6: 도착 후 자동 종료 카운트다운 배너 · 종료 신호
                    autoExitText = parsed.msg.autoExitText,
                    autoExitNow = parsed.msg.autoExitNow,
                    phoneBatteryPct = parsed.msg.phoneBatteryPct,
                    // v6.3: 경로·안내 세대 번호 · 도착 완료 요약 · 내릴 역 알림
                    guideSeq = parsed.msg.guideSeq,
                    guideActive = parsed.msg.guideActive,
                    arrivalSummary = parsed.msg.arrivalSummary,
                    arrivalEco = parsed.msg.arrivalEco,
                    alightAlert = parsed.msg.alightAlert,
                    // v6.7: 이동식 카메라 즉시 표시 · 통행료 출처 · 고속도로 이정표
                    mobileCameraNotice = parsed.msg.mobileCameraNotice,
                    tollFareSource = parsed.msg.tollFareSource,
                    highwayAheads = parsed.msg.highwayAheads,
                    lastStateAtMs = System.currentTimeMillis()
                )
            }
            is ParsedMessage.Route -> {
                // v6.3: 수신 진단(수신 시각·waypoints 수·BT 상태)
                lastRouteAtMs = System.currentTimeMillis()
                lastRoutePoints = parsed.msg.waypoints.size
                routeRecvCount++
                Log.i(TAG, "route 수신 ${parsed.msg.waypoints.size}pts mode=${parsed.msg.mode} (${diagnosticsLine()})")
                // 폰에서 내비가 시작/종료됐다 — 자동으로 떠 있던 음성 질문(듣는 중·오류) 오버레이를 걷어 낸다.
                // (사용자가 방금 탭해서 연 음성 명령 세션은 그대로 둔다.)
                val clearVoice = shouldClearVoicePrompt()
                // v2.24: 안내 중이던 경로가 비워지면(도착·중지) "경로 안내를 종료했습니다"를 잠깐 띄운다.
                val ended = parsed.msg.waypoints.isEmpty() && currentState.waypoints.isNotEmpty()
                currentState = currentState.copy(
                    waypoints = parsed.msg.waypoints,
                    // v3.8: 도보 구간 범위 — 도보 구간을 점선으로 그리는 데 쓴다
                    walkRanges = parsed.msg.walkRanges,
                    // v5.9 (8): 실시간 교통 혼잡 구간
                    trafficRanges = parsed.msg.trafficRanges,
                    totalDistance = parsed.msg.totalDistance,
                    totalDuration = parsed.msg.totalDuration,
                    travelMode = parsed.msg.mode,
                    guidanceEndedAtMs = if (ended) System.currentTimeMillis() else currentState.guidanceEndedAtMs,
                    voiceState = if (clearVoice) "idle" else currentState.voiceState,
                    voiceMessage = if (clearVoice) "" else currentState.voiceMessage
                )
            }
            is ParsedMessage.Summary -> {
                currentState = currentState.copy(
                    summaryPoints = parsed.msg.points,
                    summaryMode = parsed.msg.mode,
                    summaryTotalDistance = parsed.msg.totalDistance,
                    summaryTotalDuration = parsed.msg.totalDuration,
                    summaryChain = parsed.msg.chain,
                    summaryFareWon = parsed.msg.fareWon
                )
            }
            is ParsedMessage.Landmarks -> {
                // v2.16: 폰이 골라 보낸 주요 지점(관공서·역·주요 교차로·유명 지점) — 지도에 점+이름으로 그린다.
                currentState = currentState.copy(landmarks = parsed.msg.items)
            }
            is ParsedMessage.FuelPrices -> {
                // v2.22: 주변 주유소·충전소 가격 — 지도에 가격 라벨로 그린다(최저가 강조).
                currentState = currentState.copy(
                    fuelStations = parsed.msg.items,
                    fuelKind = parsed.msg.fuelKind
                )
            }
            is ParsedMessage.VoicePrompt -> {
                if (parsed.msg.state.isBlank() || parsed.msg.state == "idle") {
                    userVoiceAtMs = 0L
                }
                currentState = currentState.copy(
                    voiceState = parsed.msg.state,
                    voiceDestination = parsed.msg.destination,
                    voiceMode = parsed.msg.mode,
                    voiceMessage = parsed.msg.message
                )
            }
            is ParsedMessage.Step -> {
                // v6.3: 수신 진단(수신 시각·instruction 길이·BT 상태)
                lastStepAtMs = System.currentTimeMillis()
                lastInstructionLen = parsed.msg.instruction.length
                stepRecvCount++
                Log.i(TAG, "step 수신 instr=${parsed.msg.instruction.length}자 maneuver=${parsed.msg.maneuver} (${diagnosticsLine()})")
                // 실제 안내가 오고 있는데 자동으로 떠 있던 음성 질문 오버레이가 남아 있으면 지운다.
                // (내비 중 사용자가 탭해서 띄운 음성 명령·확인 오버레이는 그대로 둔다.)
                val clearVoice = parsed.msg.instruction.isNotBlank() && shouldClearVoicePrompt()
                currentState = currentState.copy(
                    instruction = parsed.msg.instruction,
                    maneuver = parsed.msg.maneuver,
                    stepDistance = parsed.msg.distance,
                    transitType = parsed.msg.transitType,
                    transitLine = parsed.msg.transitLine,
                    boardStop = parsed.msg.boardStop,
                    alightStop = parsed.msg.alightStop,
                    stopCount = parsed.msg.stopCount,
                    departTime = parsed.msg.departTime,
                    arriveTime = parsed.msg.arriveTime,
                    realtime = parsed.msg.realtime,
                    landmark = parsed.msg.landmark,
                    lanes = parsed.msg.lanes,
                    nextManeuver = parsed.msg.nextManeuver,
                    nextInstruction = parsed.msg.nextInstruction,
                    nextLandmark = parsed.msg.nextLandmark,
                    voiceState = if (clearVoice) "idle" else currentState.voiceState,
                    voiceMessage = if (clearVoice) "" else currentState.voiceMessage
                )
            }
            is ParsedMessage.Notification -> {
                if (currentState.streamNotifications) {
                    currentState = currentState.withNotification(
                        NotificationItem(
                            title = parsed.msg.title,
                            text = parsed.msg.text,
                            packageName = parsed.msg.packageName,
                            timeMs = parsed.msg.timeMs
                        )
                    )
                }
            }
            is ParsedMessage.Settings -> {
                val layoutMode = if (parsed.msg.useMiniMap) {
                    when (parsed.msg.miniMapStyle) {
                        "split" -> MapLayoutMode.MINI_SPLIT
                        "strip" -> MapLayoutMode.MINI_BOTTOM
                        // v3.0: "triple"(3분할 AR HUD) — 모르는 값도 새 기본인 3분할로 본다
                        else -> MapLayoutMode.BOTTOM_TRIPLE
                    }
                } else if (HudRenderPolicy.isBottomMode(currentState.layoutMode)) {
                    // 하단 모드를 끄면 전체 모드로 — 그 밖의 모드(전체·코너·요약)는 안경 터치로 고른 것을 유지
                    MapLayoutMode.FULL_SCREEN
                } else {
                    currentState.layoutMode // keep the layout the wearer cycled to (FULL/CORNER/SUMMARY)
                }
                currentState = currentState.copy(
                    ttsEnabled = parsed.msg.ttsEnabled,
                    // v5.2 (#5): 마일·피트 설정 삭제 — 예전 저장값이 와도 항상 km/m 로 처리한다
                    useImperial = false,
                    layoutMode = layoutMode,
                    streamNotifications = parsed.msg.streamNotifications,
                    showUpcomingSteps = parsed.msg.showUpcomingSteps,
                    notifications = if (!parsed.msg.streamNotifications) emptyList() else currentState.notifications,
                    showTurnAlert = parsed.msg.showTurnAlert,
                    tileCacheSizeMb = parsed.msg.tileCacheSizeMb,
                    showSpeed = parsed.msg.showSpeed,
                    showSpeedLimit = parsed.msg.showSpeedLimit,
                    travelMode = parsed.msg.travelMode,
                    overspeedAlert = parsed.msg.overspeedAlert,
                    overspeedChimeOnly = parsed.msg.overspeedChimeOnly,
                    mapStyle = HudRenderPolicy.normalizeMapStyle(parsed.msg.mapStyle),
                    overspeedToleranceKmh = parsed.msg.overspeedToleranceKmh,
                    hudOffsetX = parsed.msg.hudOffsetX,
                    walkArArrow = parsed.msg.walkArArrow,
                    driveArArrow = parsed.msg.driveArArrow,
                    // v4.3: 필요할 때만 차량 AR 켜기 · 카메라 보조 AR 스위치
                    arTurnOnlyEnabled = parsed.msg.arTurnOnlyEnabled,
                    cameraAssistEnabled = parsed.msg.cameraAssistEnabled,
                    // v6.2 H01: 폰 TTS 발화 중 여부 — 안경 자체 TTS 이중 발화 방지
                    phoneTtsActive = parsed.msg.phoneTtsActive,
                    // v6.3: 안경 밝기 자동 커브 · 지하철 HUD 글자/음성
                    brightnessAuto = parsed.msg.brightnessAuto,
                    brightnessStrength = parsed.msg.brightnessStrength,
                    subwayTextBig = parsed.msg.subwayTextBig,
                    subwayVoice = parsed.msg.subwayVoice
                )
                // v5.7: 폰의 `안경 상시 대기 ON/OFF` 를 안경 설정에 반영하고 대기 서비스를 켜거나 끈다.
                try {
                    val ctx = context.applicationContext
                    val want = parsed.msg.glassesStandby
                    if (StandbySetting.isEnabled(ctx) != want) {
                        StandbySetting.apply(ctx, want)
                    } else if (want && !BtStandbyService.isRunning()) {
                        BtStandbyService.start(ctx)
                    }
                } catch (_: Exception) {
                }
            }
            is ParsedMessage.StepsList -> {
                currentState = currentState.copy(
                    allSteps = parsed.msg.steps,
                    currentStepIndex = parsed.msg.currentIndex
                )
            }
            is ParsedMessage.WifiCreds -> {
                Log.i(TAG, "Received Wi-Fi creds: ssid=${parsed.msg.ssid} enabled=${parsed.msg.enabled}")
                onWifiCreds?.invoke(parsed.msg.ssid, parsed.msg.passphrase, parsed.msg.enabled)
            }
            is ParsedMessage.TileResp ->
                onTileReceived?.invoke(parsed.msg.id, parsed.msg.data)
            is ParsedMessage.TileReq -> { /* we send these, don't expect to receive */ }
            is ParsedMessage.ApkStart -> {
                try {
                    apkOutputStream?.close()
                } catch (_: Exception) {}
                apkExpectedSize = parsed.msg.totalSize
                apkExpectedChunks = parsed.msg.totalChunks
                apkExpectedSha = parsed.msg.sha256
                apkReceivedChunks = 0
                apkIndexError = ""
                val file = File(context.cacheDir, UPDATE_FILE_NAME)
                apkFile = file
                apkOutputStream = try {
                    FileOutputStream(file)
                } catch (e: Exception) {
                    Log.w(TAG, "APK 파일을 열지 못했습니다: ${e.message}")
                    null
                }
                Log.i(
                    TAG,
                    "APK receive started — ${parsed.msg.totalSize}B / ${parsed.msg.totalChunks}조각 " +
                        "(v${parsed.msg.versionName.ifBlank { parsed.msg.versionCode.toString() }})"
                )
                onApkProgress?.invoke(0, apkExpectedChunks)
            }
            is ParsedMessage.ApkChunk -> {
                try {
                    if (parsed.msg.index != apkReceivedChunks) {
                        if (apkIndexError.isEmpty()) {
                            apkIndexError = "조각 순서가 맞지 않습니다 (${parsed.msg.index}≠${apkReceivedChunks})"
                            Log.w(TAG, "APK chunk index error: $apkIndexError")
                        }
                    } else {
                        val bytes = Base64.decode(parsed.msg.data, Base64.DEFAULT)
                        apkOutputStream?.write(bytes)
                        apkReceivedChunks++
                        if (apkReceivedChunks % 20 == 0 || apkReceivedChunks == apkExpectedChunks) {
                            onApkProgress?.invoke(apkReceivedChunks, apkExpectedChunks)
                        }
                    }
                } catch (e: Exception) {
                    apkIndexError = "조각 처리 실패: ${e.message}"
                    Log.w(TAG, "APK chunk ${parsed.msg.index} failed: ${e.message}")
                }
            }
            is ParsedMessage.ApkEnd -> finishApkReceive(parsed.msg)
            is ParsedMessage.VoiceStart, is ParsedMessage.VoiceAction -> {
                /* 안경 → 폰 방향 메시지: 폰이 보낼 일은 없음 */
            }
            is ParsedMessage.VersionInfo, is ParsedMessage.ApkResult -> {
                /* 안경 → 폰 방향 메시지(안경이 보내는 version_info·apk_result): 폰이 보낼 일은 없음 */
            }
            is ParsedMessage.HudAction, is ParsedMessage.GlassesStatus -> {
                /* 안경 → 폰 방향 메시지: 안경이 보내기만 한다 */
            }
            is ParsedMessage.Resync -> { /* v6.3: 폰만 받는 요청 — 안경은 무시 */ }
            is ParsedMessage.HelloAck -> { /* v6.4.1: 핸드셰이크 응답 — 상태 변화 없음 */ }
            is ParsedMessage.Unknown -> {
                Log.w(TAG, "Unknown message: $line")
            }
        }
        onStateUpdate(currentState)
    }

    /** 사용자가 안경을 탭했을 때만 호출 — 사용자 의도로 연 음성 세션인지 기록한다. */
    private fun markUserVoiceTap() {
        userVoiceAtMs = System.currentTimeMillis()
    }

    private fun userVoiceActive(): Boolean {
        val t = userVoiceAtMs
        return t > 0L && System.currentTimeMillis() - t < USER_VOICE_HOLD_MS
    }

    /**
     * 폰에서 경로(Route)·안내(Step)가 도착할 때 자동 음성 질문을 지울지 판단한다.
     * "listening"/"error" 상태이면서 사용자가 방금 탭해 연 세션이 아닐 때만 지운다.
     */
    private fun shouldClearVoicePrompt(): Boolean {
        if (userVoiceActive()) return false
        return currentState.voiceState == "listening" || currentState.voiceState == "error"
    }

    /** 안경을 한 번 탭했을 때 목적지 음성 듣기를 요청한다(자동 요청 없음). */
    fun sendVoiceStart() {
        markUserVoiceTap()
        val w = writer ?: return
        try {
            synchronized(w) {
                w.write(ProtocolCodec.encodeVoiceStart())
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Send voice start failed: ${e.message}")
        }
    }

    /** 음성 대화 중 안경 탭/제스처 → 폰 제어 (retry | cycle | start | cancel) */
    fun sendVoiceAction(action: String, mode: String = "") {
        markUserVoiceTap()
        val w = writer ?: return
        try {
            synchronized(w) {
                w.write(ProtocolCodec.encodeVoiceAction(VoiceActionMessage(action, mode)))
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Send voice action failed: ${e.message}")
        }
    }

    /** v2.22: 터치 메뉴·음성 결과 넘기기 등 안경 동작을 폰에 알린다. */
    fun sendHudAction(action: String, value: Int = 0, text: String = "") {
        // v5.2 (#8): 안경테 1회 터치 음성 제보(`voice_report_trigger`)·취소는 **사용자가 연 음성 세션**이다.
        //   표시하지 않으면 내비 중 Step 메시지가 올 때마다 shouldClearVoicePrompt() 가
        //   폰이 막 보낸 "🎤 음성 제보 대기 중..." listening 상태를 지워 버려 반영이 끊겼다.
        if (action == "voice_report_trigger" || action == "voice_report_text" || action == "voice_cancel") markUserVoiceTap()
        val w = writer ?: return
        try {
            synchronized(w) {
                w.write(ProtocolCodec.encodeHudAction(HudActionMessage(action, value, text)))
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Send hud action failed: ${e.message}")
        }
    }

    /** v6.3: 안경 배터리 잔량을 폰에 알린다(폰 화면에 표시). */
    fun sendResync() {
        val w = writer ?: return
        try {
            synchronized(w) {
                w.write(ProtocolCodec.encodeResync())
                w.newLine()
                w.flush()
            }
            Log.i(TAG, "resync 요청 전송 (btConnected=$btConnected)")
        } catch (e: Exception) {
            Log.w(TAG, "Send resync failed: ${e.message}")
        }
    }

    /** v6.3: 안경이 받은 경로·안내 진단값(수신 시각·포인트 수·instruction 길이·BT 상태). */
    @Volatile var lastRouteAtMs: Long = 0L
        private set
    @Volatile var lastRoutePoints: Int = 0
        private set
    @Volatile var routeRecvCount: Int = 0
        private set
    @Volatile var lastStepAtMs: Long = 0L
        private set
    @Volatile var lastInstructionLen: Int = 0
        private set
    @Volatile var stepRecvCount: Int = 0
        private set

    /** v6.3: 안경 수신 진단 한 줄(로그·폰 피드백용). */
    fun diagnosticsLine(): String =
        "bt=$btConnected routeAt=$lastRouteAtMs pts=$lastRoutePoints routes=$routeRecvCount " +
            "stepAt=$lastStepAtMs instrLen=$lastInstructionLen steps=$stepRecvCount gseq=${currentState.guideSeq}"

    fun sendBatteryStatus(batteryPct: Int) {
        val w = writer ?: return
        try {
            synchronized(w) {
                w.write(ProtocolCodec.encodeGlassesStatus(GlassesStatusMessage(batteryPct)))
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Send battery status failed: ${e.message}")
        }
    }

    fun sendTileRequest(z: Int, x: Int, y: Int, id: String) {        val w = writer ?: return
        try {
            val json = ProtocolCodec.encodeTileReq(TileRequestMessage(id = id, z = z, x = x, y = y))
            synchronized(w) {
                w.write(json)
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Send tile req failed: ${e.message}")
        }
    }

    // ── v2.21: 안경 앱 펌업 수신 ─────────────────────────────────────

    /** 접속 직후 내 앱 버전을 폰에 알린다 — 폰이 새 버전을 밑어 줄지 판단한다. */
    fun sendVersionInfo() {
        val w = writer
        if (w == null) {
            Log.w(TAG, "version_info: writer 없음(아직 연결 전)")
            return
        }
        try {
            val json = ProtocolCodec.encodeVersionInfo(GlassesVersionMessage(appVersionCode, appVersionName))
            synchronized(w) {
                w.write(json)
                w.newLine()
                w.flush()
            }
            Log.i(TAG, "version_info 전송: v$appVersionName ($appVersionCode)")
        } catch (e: Exception) {
            Log.w(TAG, "version_info 전송 실패: ${e.message}")
        }
    }

    private fun sendApkResult(ok: Boolean, message: String) {
        val w = writer ?: return
        try {
            val json = ProtocolCodec.encodeApkResult(ApkResultMessage(ok, message))
            synchronized(w) {
                w.write(json)
                w.newLine()
                w.flush()
            }
        } catch (e: Exception) {
            Log.w(TAG, "apk_result 전송 실패: ${e.message}")
        }
    }

    /**
     * `apk_end` — 받은 APK 의 크기·SHA-256 을 원본과 대조한다.
     * 검증을 통과하면 `apk_result(ok)` 를 폰에 보내고 [onApkReceived] 로 설치 화면을 연다.
     * 실패하면 파일을 지우고 `apk_result(false)` 를 보낸다(다시 밑어 달라고 폰이 알 수 있게).
     */
    private fun finishApkReceive(end: ApkEndMessage) {
        try { apkOutputStream?.flush() } catch (_: Exception) {}
        try { apkOutputStream?.close() } catch (_: Exception) {}
        apkOutputStream = null
        val file = apkFile
        apkFile = null
        val expectedSize = apkExpectedSize
        val expectedSha = end.sha256.ifBlank { apkExpectedSha }
        apkExpectedSize = 0L
        apkExpectedChunks = 0
        apkExpectedSha = ""
        apkReceivedChunks = 0
        val indexError = apkIndexError
        apkIndexError = ""

        if (indexError.isNotEmpty()) {
            Log.w(TAG, "APK receive failed: $indexError")
            try { file?.delete() } catch (_: Exception) {}
            sendApkResult(false, indexError)
            onApkFailed?.invoke("$indexError — 다시 받아 주세요")
            return
        }

        if (file == null || !file.exists() || file.length() <= 0L) {
            Log.w(TAG, "APK file missing after receive")
            sendApkResult(false, "받은 파일이 없습니다")
            onApkFailed?.invoke("받은 파일이 없습니다")
            return
        }
        if (expectedSize > 0L && file.length() != expectedSize) {
            val reason = "크기가 다릅니다 (${file.length()}/$expectedSize)"
            Log.w(TAG, reason)
            file.delete()
            sendApkResult(false, reason)
            onApkFailed?.invoke(reason)
            return
        }
        if (expectedSha.isNotBlank()) {
            val actual = try {
                java.io.FileInputStream(file).use { ApkTransfer.sha256Hex(it) }
            } catch (e: Exception) {
                Log.w(TAG, "해시 계산 실패: ${e.message}")
                ""
            }
            if (!ReleaseManifest.sha256Matches(expectedSha, actual)) {
                val reason = "SHA-256 불일치"
                Log.w(TAG, "$reason (기대 ${expectedSha.take(12)}… / 실제 ${actual.take(12)}…)")
                file.delete()
                sendApkResult(false, reason)
                onApkFailed?.invoke("$reason — 다시 받아 주세요")
                return
            }
        }
        Log.i(TAG, "APK 수신·검증 완료: ${file.length()}B")
        sendApkResult(true, "안경 앱 준비 완료 (${file.length()}B)")
        onApkReceived?.invoke(file)
    }
}
