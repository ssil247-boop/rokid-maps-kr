package com.rokid.hud.phone

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * v2.x 알림 미러링 + **v5.4 순정 내비 알림 연동**을 함께 담당하는 유일한 알림 리스너 서비스.
 *
 * - v5.4: 순정 내비 알림 연동 모드([MirrorNavSetting])가 ON 이면, 지원 패키지(네이버지도·티맵·
 *   카카오내비·카카오맵)의 진행 중 알림을 [ExternalNavNotificationParser] 로 해석해
 *   [HudStreamingService.onExternalNavNotification] 로 넘긴다(안경 하단 3분할 연동 HUD).
 *   해석되지 않는 일반 알림은 기존 알림 미러링 경로를 그대로 탄다.
 * - **v6.6**:
 *   1. 리스너 연결·스트리밍 서비스 바인딩·연동 ON·안경 재연결 때 이미 떠 있는 `activeNotifications` 를
 *      즉시 스캔한다([scanActiveMirrorNotifications]) — 알림을 새로 올리지 않는 순정 앱도 바로 잡힌다.
 *   2. 네이버지도 차량 알림처럼 커스텀 `RemoteViews` 로만 오는 알림은 [RemoteViewsTextExtractor] 로
 *      보이는 글자(거리·지명·도착시각·남은시간)와 회전 아이콘 힌트를 꺼내 해석한다.
 *   3. 지원 내비 알림이 오면 연동 ON 일 때만 [HudStreamingService] 스트리밍 서버를 자동 시작한다
 *      (Android 12+ 백그라운드 시작 제한은 try/catch 로 막고 설정 카드에 안내를 남긴다).
 *   4. 설정 카드에 1줄 진단([MirrorNotificationDiagnostic])을 남긴다 — 원문 없이 구조 신호만.
 * - **v6.6.1**: 실기기 `EXTRA 17자 / RV 0줄 · 파싱 FAIL` 핫픽스
 *   1. [RemoteViewsTextExtractor] 가 `bigContentView`·`contentView`·`headsUpContentView` 3뷰를 모두 보고
 *      `mActions` 리플렉션(Layer 1) → 패키지 컨텍스트 `apply()`(Layer 2) 순으로 꺼낸다.
 *   2. `EXTRA_TEXT_LINES`(CharSequence[]) · `EXTRA_SUMMARY_TEXT` 도 추가 폴백 글자로 넣는다.
 *   3. 구조 진단 1줄(`EX17/RV0 · cv1/bcv1/hv0 · mAct=9 · txb · FAIL(패턴미일치) · err=…`).
 *   4. 비지원 패키지(시스템 `다른 앱 위에 표시` 알림 등) · 비진행중(`isOngoing=false`) 이면서 파싱 실패인
 *      알림은 유효한 내비 상태·진단을 덮어쓰지 않는다(유효한 진행 중 알림이 없을 때만 FAIL 진단 기록).
 * - **v6.6.2**: 설정 카드 원문 확인·복사 패치 — 진행 중 순정 내비 알림(도착·파싱 성공·가드 통과 FAIL)일 때만
 *   원문 미리보기를 메모리([MirrorNotificationDiagnostic.recordRawPreview])에 기억한다(로그·파일·네트워크·BT·GitHub 전송 0).
 * - **접근성 서비스·화면 크롤링 없음** — 순수 `NotificationListenerService` 만 사용한다.
 * - 서비스는 하나만 등록한다(중복 서비스 등록 금지) — Manifest 에 이 서비스 하나만 선언돼 있다.
 * - 연동 설정 OFF(기본)면 `handleMirrorNotification`·`scanActiveMirrorNotifications` 모두 즉시 빠져나가
 *   v6.4.2 자체 내비와 100% 격리된다(알림 스캔 0 · 자동 시작 0 · 음소거 0).
 */
class HudNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "HudNotifListener"

        /** v6.6: 연결된 리스너 인스턴스 — 같은 프로세스의 서비스·Activity 가 재스캔을 요청할 때만 쓴다. */
        @Volatile private var activeRequester: (() -> Unit)? = null

        /**
         * v6.6: 연동 ON 직후·안경 재연결 때 [HudStreamingService] 가 호출하는 안전한 재스캔 요청.
         * 리스너가 연결돼 있지 않으면 false(크래시 없음).
         */
        fun requestActiveScan(): Boolean {
            val req = activeRequester ?: return false
            return try {
                req()
                true
            } catch (t: Throwable) {
                Log.w(TAG, "requestActiveScan 실패: ${t.javaClass.simpleName} ${t.message}")
                false
            }
        }
    }

    private var streamingService: HudStreamingService? = null
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            streamingService = (service as? HudStreamingService.LocalBinder)?.getService()
            bound = streamingService != null
            Log.i(TAG, "HudStreamingService 바인딩 완료 — 떠 있던 순정 내비 알림 재스캔")
            // v6.6: 스트리밍 서비스 바인딩이 끝나면 그 사이 이미 떠 있던 알림을 다시 스캔한다.
            scanActiveMirrorNotifications()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            streamingService = null
            bound = false
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeRequester = { scanActiveMirrorNotifications() }
        try {
            val intent = Intent(this, HudStreamingService::class.java)
            bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            Log.w(TAG, "HudStreamingService bind 실패: ${e.message}")
        }
        Log.i(TAG, "Notification listener connected")
        // v6.6: 리스너가 막 연결됐을 때 이미 떠 있는 순정 내비 알림을 즉시 스캔(바인딩 완료 후 한 번 더).
        scanActiveMirrorNotifications()
    }

    override fun onListenerDisconnected() {
        activeRequester = null
        if (bound) {
            try { unbindService(connection) } catch (_: Exception) {}
            bound = false
        }
        streamingService = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        activeRequester = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return

        // v6.6 → v6.6.1: 순정 내비 알림 연동 ON 이면 지원 앱 알림을 연동 경로(RemoteViews 포함)로 먼저 처리.
        if (handleMirrorNotification(sbn)) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

        if (!getSharedPreferences("rokid_hud_prefs", Context.MODE_PRIVATE).getBoolean("stream_notifications", true)) return

        if (title.isNullOrBlank() && text.isNullOrBlank()) return

        // v3.3: 금융·인증(은행/카드/OTP/인증번호/본인확인 등) 알림은 안경으로 미러링하지 않는다.
        if (!NotificationMirrorFilter.shouldMirror(sbn.packageName, title, text)) {
            Log.d(TAG, "Notification from ${sbn.packageName} blocked by privacy filter")
            return
        }

        // v6.0 S4-03: 알림 제목·본문 평문 로그 제거(패키지·길이만)
        Log.d(TAG, "Notification from ${sbn.packageName}: title=${title?.length ?: 0} text=${text?.length ?: 0}")
        streamingService?.sendNotification(title, text, sbn.packageName)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        // v6.6: 순정 내비 알림이 사라졌을 때 — 같은 앱의 **진행 중 내비 알림**이 더 없을 때만 연동 상태를 해제한다.
        if (ExternalNavNotificationParser.isSupportedPackage(sbn.packageName)) {
            if (MirrorNavSetting.loadCached(this) && !hasOtherActiveNavNotification(sbn)) {
                streamingService?.onExternalNavNotificationRemoved(sbn.packageName)
            }
        }
        Log.d(TAG, "Notification removed: ${sbn.packageName}")
    }

    /**
     * v6.6: 이미 떠 있는 진행 중 알림(`activeNotifications`)을 즉시 스캔해 연동 상태로 반영한다.
     *
     * - 연동 설정이 OFF 면 즉시 0 을 돌려준다(v6.4.2 자체 내비 100% 격리).
     * - 리스너 연결·서비스 바인딩·연동 ON·안경 재연결 때 호출된다.
     * - 오래된 알림부터 처리해 **가장 최신 알림**이 마지막에 반영되게 한다.
     */
    fun scanActiveMirrorNotifications(): Int {
        if (!MirrorNavSetting.loadCached(this)) return 0
        var handled = 0
        try {
            val active = activeNotifications ?: return 0
            val navs = active
                .filter { it.packageName != packageName && ExternalNavNotificationParser.isSupportedPackage(it.packageName) }
                .sortedBy { it.postTime }
            for (sbn in navs) {
                try {
                    if (handleMirrorNotification(sbn)) handled++
                } catch (t: Throwable) {
                    Log.w(TAG, "activeNotifications 항목 처리 실패: ${t.javaClass.simpleName} ${t.message}")
                }
            }
            if (handled > 0) Log.i(TAG, "activeNotifications 스캔 — ${handled}건 반영")
        } catch (t: Throwable) {
            Log.w(TAG, "activeNotifications 스캔 실패: ${t.javaClass.simpleName} ${t.message}")
        }
        return handled
    }

    /**
     * v6.6: 지원 내비 앱 알림 하나를 해석한다.
     * @return true 면 순정 내비 알림으로 소비됨(일반 알림 미러링으로 내려보내지 않음)
     */
    private fun handleMirrorNotification(sbn: StatusBarNotification): Boolean {
        if (!MirrorNavSetting.loadCached(this)) return false
        if (sbn.packageName == packageName) return false
        if (!ExternalNavNotificationParser.isSupportedPackage(sbn.packageName)) return false

        // v6.6: 지원 내비 알림이 오면 스트리밍 서버를 자동으로 켠다(연동 ON 일 때만 · 실패해도 크래시 0).
        ensureStreamingServiceStarted()

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        // v6.6.1: 추가 폴백 글자 — EXTRA_TEXT_LINES(CharSequence[]) · EXTRA_SUMMARY_TEXT
        val textLines: List<String> = try {
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?: emptyList()
        } catch (_: Throwable) { emptyList() }
        val summaryText: String? = try {
            extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
        } catch (_: Throwable) { null }

        // v6.6.1: 네이버지도 차량 알림처럼 EXTRA 가 비고 커스텀 RemoteViews 로만 오는 알림은 3뷰·mActions 로 꺼낸다.
        val rv = RemoteViewsTextExtractor.extract(this, sbn.notification, sbn.packageName)
        val extraChars = listOf(title, text, subText, bigText, summaryText).sumOf { it?.trim()?.length ?: 0 } +
            textLines.sumOf { it.length }
        val extraKeys = MirrorNotificationDiagnostic.extraKeyFlags(
            hasTitle = !title.isNullOrBlank(),
            hasText = !text.isNullOrBlank(),
            hasBigText = !bigText.isNullOrBlank(),
            hasTextLines = textLines.isNotEmpty(),
            hasSummaryText = !summaryText.isNullOrBlank(),
            hasSubText = !subText.isNullOrBlank()
        )
        val rvFailed = rv.rvFailed
        val rvError = listOf(rv.applyError, rv.reflectError)
            .filter { it.isNotBlank() }.distinct().joinToString("/")
        val sourceKey = MirrorNavSource.fromPackage(sbn.packageName)?.key.orEmpty()

        // 도착·안내 종료 문구 판정 — `안내종료` 버튼 라벨은 제외(도착이 아니다).
        val combined = buildList {
            add(bigText); add(text); add(subText); add(summaryText); add(title)
            addAll(textLines); addAll(rv.texts)
        }
            .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .filterNot { AutoExitOnArrivalPolicy.isActionButtonLabel(it) }
            .distinct()
            .joinToString(" ")

        if (AutoExitOnArrivalPolicy.isArrivalText(combined)) {
            MirrorNotificationDiagnostic.record(
                MirrorNotificationDiagnostic.formatArrival(
                    sourceKey, extraChars, rv.texts.size, rvFailed,
                    hasContentView = rv.hasContentView,
                    hasBigContentView = rv.hasBigContentView,
                    hasHeadsUpContentView = rv.hasHeadsUpContentView,
                    actionsCount = rv.actionsCount,
                    extraKeys = extraKeys,
                    error = rvError
                )
            )
            // v6.6.2: 원문 확인·복사용 미리보기(메모리에만 · 로그 금지)
            recordMirrorRawPreview(title, text, bigText, textLines, summaryText, subText, rv.texts, extraKeys)
            streamingService?.onMirrorArrivalText(combined)
            // v6.6.2: 원문 텍스트는 절대 Log 에 남기지 않는다(글자 수만)
            val arrivalChars = combined.length
            Log.d(TAG, "External nav arrival text detected: chars=$arrivalChars")
            return true
        }

        val parsed = ExternalNavNotificationParser.parse(
            sbn.packageName, title, text, subText, bigText,
            remoteViewsTexts = rv.texts, iconHint = rv.iconHint,
            textLines = textLines, summaryText = summaryText
        )
        if (parsed != null) {
            MirrorNotificationDiagnostic.record(
                MirrorNotificationDiagnostic.format(
                    sourceKey = sourceKey,
                    extraChars = extraChars,
                    rvLines = rv.texts.size,
                    rvFailed = rvFailed,
                    parsedOk = true,
                    mode = parsed.mode,
                    hasContentView = rv.hasContentView,
                    hasBigContentView = rv.hasBigContentView,
                    hasHeadsUpContentView = rv.hasHeadsUpContentView,
                    actionsCount = rv.actionsCount,
                    extraKeys = extraKeys,
                    error = rvError
                )
            )
            // v6.6.2: 원문 확인·복사용 미리보기(메모리에만 · 로그 금지)
            recordMirrorRawPreview(title, text, bigText, textLines, summaryText, subText, rv.texts, extraKeys)
            streamingService?.onExternalNavNotification(parsed)
            Log.d(TAG, "External nav notification: ${parsed.source.key} mode=${parsed.mode} rv=${rv.texts.size} hint=${rv.imageHints.size} mAct=${rv.actionsCount}")
            return true
        }

        // v6.6.1: 비내비 알림(광고·비진행중·시스템 오버레이 등)은 유효한 내비 상태·진단을 덮어쓰지 않는다.
        //          - 진행 중이 아니면(isOngoing=false) 파싱 실패 진단조차 남기지 않는다.
        //          - 유효한 진행 중 내비 알림이 이미 떠 있으면 기존 진단 줄을 유지한다.
        //          - 진행 중인데 파싱 실패이고 유효한 내비 알림이 없을 때만 진단을 기록(다음 핫픽스 단서).
        val ongoing = sbn.isOngoing || (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val validActive = hasValidActiveNavNotification(excluding = sbn)
        if (MirrorNavPolicy.shouldIgnoreNonNav(ongoing, validActive)) {
            Log.d(
                TAG,
                "순정 내비 알림 아님 — 진단 유지: pkg=${sbn.packageName} ongoing=$ongoing rv=${rv.texts.size} mAct=${rv.actionsCount}"
            )
            return false
        }
        MirrorNotificationDiagnostic.record(
            MirrorNotificationDiagnostic.format(
                sourceKey = sourceKey,
                extraChars = extraChars,
                rvLines = rv.texts.size,
                rvFailed = rvFailed,
                parsedOk = false,
                hasContentView = rv.hasContentView,
                hasBigContentView = rv.hasBigContentView,
                hasHeadsUpContentView = rv.hasHeadsUpContentView,
                actionsCount = rv.actionsCount,
                extraKeys = extraKeys,
                error = rvError
            )
        )
        // v6.6.2: 비내비 가드를 통과한 진행 중 내비 알림만 원문 미리보기를 남긴다(메모리에만 · 로그 금지)
        recordMirrorRawPreview(title, text, bigText, textLines, summaryText, subText, rv.texts, extraKeys)
        return false
    }

    /**
     * v6.6.2: 설정 카드 `마지막 알림 원문`·`원문 복사`용 미리보기를 메모리에만 기억한다.
     *
     * - 호출 시점: 도착 문구 · 파싱 성공 · 비내비 가드를 통과한 진행 중 내비 FAIL 때만(비내비·시스템 알림 제외).
     * - **로그·파일·네트워크·BT·GitHub 로 보내지 않는다** — [MirrorNotificationDiagnostic] 메모리뿐이다.
     */
    private fun recordMirrorRawPreview(
        title: String?,
        text: String?,
        bigText: String?,
        textLines: List<String>,
        summaryText: String?,
        subText: String?,
        rvTexts: List<String>,
        extraKeys: String
    ) {
        try {
            MirrorNotificationDiagnostic.recordRawPreview(
                MirrorNotificationDiagnostic.formatRawPreview(
                    title = title, text = text, bigText = bigText,
                    textLines = textLines, summaryText = summaryText, subText = subText,
                    rvTexts = rvTexts, extraKeys = extraKeys
                )
            )
        } catch (_: Throwable) {}
    }

    /**
     * v6.6.1: 지금 떠 있는 다른 알림 중 **유효하게 파싱되는 진행 중 순정 내비 알림**이 있는가.
     * 파싱 실패한 비내비 알림이 기존 진단·상태를 덮어쓰지 않게 하는 가드다.
     */
    private fun hasValidActiveNavNotification(excluding: StatusBarNotification? = null): Boolean {
        return try {
            val active = activeNotifications ?: return false
            active.any { other ->
                other.packageName != packageName &&
                    ExternalNavNotificationParser.isSupportedPackage(other.packageName) &&
                    !(excluding != null && other.packageName == excluding.packageName &&
                        other.id == excluding.id && other.tag == excluding.tag) &&
                    (other.isOngoing || (other.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) &&
                    parseForCheck(other) != null
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * v6.6: 연동 ON 이고 스트리밍 서비스가 아직 안 떠 있으면 `HudStreamingService` 를 전경 서비스로 시작한다.
     * Android 12+ 백그라운드 시작 제한(`ForegroundServiceStartNotAllowedException` 등)은 조용히 잡고
     * 설정 카드 안내([MirrorNotificationDiagnostic.noteAutoStart])에 차단 사실을 남긴다.
     */
    private fun ensureStreamingServiceStarted() {
        if (!MirrorNavSetting.loadCached(this)) return
        if (HudStreamingService.isServiceRunning()) return
        try {
            val intent = Intent(this, HudStreamingService::class.java).apply {
                action = HudStreamingService.ACTION_START_MIRROR_SERVER
            }
            ContextCompat.startForegroundService(this, intent)
            MirrorNotificationDiagnostic.noteAutoStart(true)
            Log.i(TAG, "순정 내비 알림 수신 — HudStreamingService 자동 시작 요청")
        } catch (t: Throwable) {
            val name = t.javaClass.simpleName
            MirrorNotificationDiagnostic.noteAutoStart(false, name)
            Log.w(TAG, "HudStreamingService 자동 시작 차단: $name ${t.message}")
        }
    }

    /** v6.6: 방금 사라진 알림 말고 **같은 패키지의 진행 중 내비 알림**이 아직 남아 있는가. */
    private fun hasOtherActiveNavNotification(removed: StatusBarNotification): Boolean {
        return try {
            val active = activeNotifications ?: return false
            active.any { other ->
                other.packageName == removed.packageName &&
                    !(other.id == removed.id && other.tag == removed.tag) &&
                    parseForCheck(other) != null
            }
        } catch (_: Throwable) {
            false
        }
    }

    /** v6.6: 남아 있는 알림 하나가 내비 알림으로 해석되는지 확인(진단 기록 없음). */
    private fun parseForCheck(sbn: StatusBarNotification): MirrorNavState? {
        return try {
            val extras = sbn.notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
            val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            val textLines: List<String> = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } } ?: emptyList()
            val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
            val rv = RemoteViewsTextExtractor.extract(this, sbn.notification, sbn.packageName)
            ExternalNavNotificationParser.parse(
                sbn.packageName, title, text, subText, bigText,
                remoteViewsTexts = rv.texts, iconHint = rv.iconHint,
                textLines = textLines, summaryText = summaryText
            )
        } catch (_: Throwable) {
            null
        }
    }
}
