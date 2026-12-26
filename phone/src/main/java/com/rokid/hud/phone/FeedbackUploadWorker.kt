package com.rokid.hud.phone

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * v6.4 (지시 3): **내비 종료 시 음성 제보 일괄 자동 업로드** — 순수 Kotlin 정책(JVM 테스트 대상).
 *
 * 주행 중 안경 원터치 음성 제보는 폰 로컬 `filesDir/fieldreports/` 에만 쌓아 두고,
 * 내비가 끝났을 때(도착·취소·종료) 버튼 없이 [FeedbackUploadWorker] 가 한 번에 비공개 GitHub
 * `feedback/` 폴더로 올린다. 실패한 항목은 로컬에 남겨 두고 다음 실행에서 다시 시도한다.
 */
object FeedbackBatchPolicy {

    const val WORK_NAME = "balni_feedback_upload"
    /** 파일 이름 규칙 — `feedback_<epoch>.json` / `feedback_<epoch>.m4a` */
    private val NAME_RE = Regex("^feedback_(\\d+)\\.(json|m4a)$")

    /** `feedback_<epoch>.json` 이름에서 epoch(ms) 를 꺼낸다. 규칙이 아니면 null. */
    fun epochOf(fileName: String): Long? = NAME_RE.matchEntire(fileName)?.groupValues?.get(1)?.toLongOrNull()

    /**
     * 업로드할 항목 목록 — 로컬 JSON 을 오래된 것부터(epoch 오름차순) 고른다.
     * JSON 이 없는 고아 `.m4a` 는 올리지 않는다(메타 없는 음성 금지).
     */
    fun pendingJsonNames(fileNames: List<String>): List<String> =
        fileNames.mapNotNull { n ->
            val m = NAME_RE.matchEntire(n) ?: return@mapNotNull null
            if (m.groupValues[2] != "json") null else epochOf(n)?.let { n to it }
        }.sortedBy { it.second }.map { it.first }

    /** JSON 하나에 함께 올릴 오디오 파일 이름 (없으면 null). */
    fun audioNameFor(jsonName: String, hasAudio: Boolean): String? {
        if (!hasAudio) return null
        val epoch = epochOf(jsonName) ?: return null
        return VoiceFeedbackPolicy.fileNameOf(epoch, "m4a")
    }

    /** 한 번의 업로드 실행 결과 — 남은 항목·실패 수. */
    data class BatchResult(
        val uploaded: Int,
        val failed: Int,
        val remaining: Int,
        val retry: Boolean = failed > 0 || remaining > 0,
        /** v0.82 (#20): 인증·권한 같은 영구 실패 — 재시도해도 소용없다 */
        val permanent: Boolean = false
    )
}

/**
 * v6.4: **WorkManager 일괄 업로드 작업자** — 앱이 닫혀도(내비 종료 후 자동 종료) 네트워크가 잡히면
 * `fieldreports/` 의 대기 피드백을 비공개 GitHub `feedback/` 로 올린다.
 *  - 저장소·토큰이 설정되지 않았으면 아무 것도 하지 않고 로컬 보관만 유지한다(성공 종료).
 *  - 공개 저장소(`private=false`)면 절대 올리지 않는다(성공 종료·로컬 보관).
 *  - 네트워크 오류 등 실패는 `Result.retry()` 로 남겨 지수 백오프 재시도를 요청한다.
 */
class FeedbackUploadWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        // v0.82 (#20 FEEDBACK-UPLOAD-RETRY-FIX-01): MAX_ATTEMPTS 를 실제로 적용 — 시도 상한을 넘으면 재시도를 멈춘다(무한 재시도 고착 방지)
        if (runAttemptCount >= MAX_ATTEMPTS) {
            Log.w(TAG, "feedback batch 재시도 상한(${MAX_ATTEMPTS}) 초과 — 로컬 보관만 하고 중단")
            return Result.failure()
        }
        return try {
            val dir = File(applicationContext.filesDir, VoiceFeedbackPolicy.DIR_NAME)
            // v6.4.1: 저장소 입력란이 비어 있으면 기본 비공개 저장소(ssil247-boop/Balni-navi-feedback-)를 쓴다.
            //   토큰은 사용자가 입력한 것만 쓴다(하드코딩 0). private==true 검사는 uploadPendingBatch 안에서 그대로 한다.
            val repo = FeedbackSettings.effectiveRepo(applicationContext)
            val token = FeedbackSettings.loadToken(applicationContext)
            if (!VoiceFeedbackPolicy.isConfigured(repo, token)) {
                Log.i(TAG, "feedback batch skipped — 저장소 미설정(로컬 보관만)")
                return Result.success()
            }
            val uploader = VoiceFeedbackUploader(applicationContext)
            val result = uploader.uploadPendingBatch(repo, token)
            Log.i(TAG, "feedback batch done — uploaded=${result.uploaded} failed=${result.failed} remaining=${result.remaining} permanent=${result.permanent}")
            when {
                // v0.82 (#20): 인증·권한 실패(401/403/404) → 영구 실패로 재시도 중단
                result.permanent -> Result.failure()
                result.retry -> if (runAttemptCount + 1 >= MAX_ATTEMPTS) Result.failure() else Result.retry()
                else -> Result.success()
            }
        } catch (e: Exception) {
            Log.w(TAG, "feedback batch error: ${e.javaClass.simpleName}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "FeedbackUploadWorker"
        /** 최대 재시도(지수 백오프) — 실패가 계속되면 로컬에 남기고 다음 내비 종료 때 다시 시도한다. */
        private const val MAX_ATTEMPTS = 5
    }
}

/** v6.4: 내비 종료(도착·취소·종료) 시 피드백 일괄 업로드 작업을 예약한다. */
object FeedbackUploadScheduler {

    /**
     * v0.77 (FEEDBACK-LOCAL-SYNC-01): **다음 실행 때 자동 재시도** — 로컬 큐에 못 올린 JSON 이 남아 있을 때만 예약한다.
     * (앱 시작·서비스 시작에서 호출. 실패분은 그대로 남아 네트워크가 잡히면 WorkManager 가 올린다.)
     */
    fun enqueueIfPending(context: Context): Boolean {
        return try {
            val dir = File(context.applicationContext.filesDir, VoiceFeedbackPolicy.DIR_NAME)
            val names = dir.listFiles()?.filter { it.isFile }?.map { it.name } ?: emptyList()
            if (FeedbackBatchPolicy.pendingJsonNames(names).isEmpty()) return false
            enqueue(context)
        } catch (e: Exception) {
            Log.w("FeedbackUploadScheduler", "재시도 예약 확인 실패: ${e.javaClass.simpleName}")
            false
        }
    }

    /** 버튼 없이 자동으로 예약 — 네트워크 연결이 있을 때만 실행, 실패 시 지수 백오프 재시도. */
    fun enqueue(context: Context): Boolean {
        return try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<FeedbackUploadWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(FeedbackBatchPolicy.WORK_NAME)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(FeedbackBatchPolicy.WORK_NAME, ExistingWorkPolicy.KEEP, request)
            true
        } catch (e: Exception) {
            Log.w("FeedbackUploadScheduler", "일괄 업로드 예약 실패: ${e.javaClass.simpleName}")
            false
        }
    }
}
