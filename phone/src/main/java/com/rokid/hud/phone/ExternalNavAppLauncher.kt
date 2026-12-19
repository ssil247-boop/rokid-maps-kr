package com.rokid.hud.phone

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log

/**
 * v5.5: 순정 내비 앱 실행 결과(순수 데이터).
 *
 * @param launched 실제로 순정 내비 앱을 열었는가
 * @param url 마지막으로 시도한 딥링크 URL
 * @param targetPackage 실제로 열린 패키지(폴백으로 카카오맵이 열리면 `net.daum.android.map`)
 * @param notInstalled 지원 앱이 하나도 설치되어 있지 않아 열지 못했는가
 * @param message 실패 사유(진단용)
 */
data class ExternalNavLaunchResult(
    val app: PreferredMirrorApp,
    val launched: Boolean,
    val url: String = "",
    val targetPackage: String = "",
    val notInstalled: Boolean = false,
    val message: String = ""
)

/**
 * v5.5: **순정 내비 앱 런처** — [ExternalNavLauncher] 가 만든 공식 딥링크를 실제로 실행한다.
 *
 * - Android 11+ 패키지 가시성은 Manifest `<queries>`(패키지 4종 + 스킴 nmap·tmap·kakaonavi·kakaomap)로 확보한다.
 * - 후보 URL 을 앞에서부터 `queryIntentActivities` 로 확인해 처리할 수 있는 앱이 있을 때만 시작한다.
 * - 앱이 없으면 `notInstalled=true` → 화면에서 안내 토스트를 띄운다(임의로 스토어를 열지 않는다).
 * - **접근성 서비스·화면 크롤링 없음** — 공개 URL Scheme 으로 목적지를 넘기는 것만 한다.
 */
object ExternalNavAppLauncher {

    private const val TAG = "ExternalNavAppLauncher"

    /** 이 URL 을 처리할 수 있는 앱의 패키지 이름 — 없으면 null. */
    fun resolveUrlPackage(context: Context, url: String): String? {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            val list = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            list.firstOrNull()?.activityInfo?.packageName
        } catch (e: Exception) {
            Log.w(TAG, "URL 조회 실패($url): ${e.message}")
            null
        }
    }

    /** 패키지가 설치되어 있는지. */
    fun isPackageInstalled(context: Context, pkg: String): Boolean {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** 지원 앱(본체 또는 폴백) 중 하나라도 설치되어 있는지. */
    fun isAppInstalled(context: Context, app: PreferredMirrorApp): Boolean =
        app.allPackages.any { isPackageInstalled(context, it) }

    /**
     * 목적지·이동수단을 순정 내비 앱에 넘긴다 — [ExternalNavLauncher.routeUrls] 후보를 순서대로 시도.
     */
    fun launchRoute(
        context: Context,
        lat: Double,
        lng: Double,
        name: String,
        mode: TravelMode,
        app: PreferredMirrorApp
    ): ExternalNavLaunchResult {
        val urls = ExternalNavLauncher.routeUrls(app, lat, lng, name, mode, context.packageName)
        return launchFirstResolvable(context, app, urls)
    }

    /** 목적지 없이 순정 내비 앱만 바로 연다(메인 화면). */
    fun openApp(context: Context, app: PreferredMirrorApp): ExternalNavLaunchResult {
        val urls = ExternalNavLauncher.mainUrls(app, context.packageName).toMutableList()
        val viaUrl = launchFirstResolvable(context, app, urls)
        if (viaUrl.launched || viaUrl.notInstalled) return viaUrl
        // 스킴이 해석되지 않으면 패키지 런치 인텐트로 한 번 더 시도한다.
        for (pkg in app.allPackages) {
            try {
                val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: continue
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                return ExternalNavLaunchResult(app, launched = true, url = "package:$pkg", targetPackage = pkg)
            } catch (e: Exception) {
                Log.w(TAG, "패키지 런치 실패($pkg): ${e.message}")
            }
        }
        return ExternalNavLaunchResult(
            app, launched = false, url = urls.firstOrNull().orEmpty(), notInstalled = true,
            message = "no_activity"
        )
    }

    private fun launchFirstResolvable(
        context: Context,
        app: PreferredMirrorApp,
        urls: List<String>
    ): ExternalNavLaunchResult {
        var lastUrl = ""
        var failedResolved = false
        var lastMessage = ""
        for (url in urls) {
            lastUrl = url
            val target = resolveUrlPackage(context, url) ?: continue
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                Log.i(TAG, "순정 내비 실행: ${app.labelKo} → $target ($url)")
                return ExternalNavLaunchResult(app, launched = true, url = url, targetPackage = target)
            } catch (e: Exception) {
                failedResolved = true
                lastMessage = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "딥링크 시작 실패($url → $target): $lastMessage")
            }
        }
        val installed = isAppInstalled(context, app)
        return ExternalNavLaunchResult(
            app = app,
            launched = false,
            url = lastUrl,
            targetPackage = "",
            notInstalled = !installed && !failedResolved,
            message = if (failedResolved) lastMessage else "no_activity"
        )
    }
}
