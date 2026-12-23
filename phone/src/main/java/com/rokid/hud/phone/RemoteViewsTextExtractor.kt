package com.rokid.hud.phone

import android.app.Notification
import android.content.Context
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView

/**
 * v6.6: 순정 내비(네이버지도 등)의 **커스텀 RemoteViews 알림**에서 화면에 보이는 글자와
 * 아이콘 힌트(회전 방향)를 안전하게 꺼내는 도우미.
 *
 * - 네이버지도 차량 알림처럼 `Notification.EXTRA_TEXT` 가 비어 있고 `contentView`/`bigContentView`
 *   커스텀 레이아웃(`69m`, `경인교육대학교`, `6.8km · 오후 3:10 · 19분`, `안내종료` 버튼)으로만
 *   내용이 오는 알림을 읽기 위한 것이다.
 * - OEM 테마·OS 버전에 따라 `apply()` 가 던지는 예외는 전부 잡아 빈 결과로 돌려준다(앱 크래시 0).
 * - 접근성 서비스·화면 캡처 없음 — 알림으로 받은 RemoteViews 객체만 펼쳐 본다.
 */
object RemoteViewsTextExtractor {
    private const val TAG = "RvTextExtractor"

    /** 한 알림에서 읽는 최대 글자 조각 수(방어 상한). */
    const val MAX_LINES = 24
    /** 조각 하나의 최대 길이(방어 상한). */
    const val MAX_LINE_LEN = 120

    data class Result(
        val texts: List<String> = emptyList(),
        val imageHints: List<String> = emptyList(),
        val attempted: Boolean = false,
        val failed: Boolean = false
    ) {
        val iconHint: String get() = imageHints.joinToString(" ")
        val lineCount: Int get() = texts.size
    }

    /** 알림의 `bigContentView`·`contentView` 에서 보이는 TextView 글자와 ImageView 힌트를 꺼낸다. */
    fun extract(context: Context, notification: Notification?): Result {
        val n = notification ?: return Result()
        val sources = ArrayList<RemoteViews>(2)
        try {
            n.bigContentView?.let { rv -> if (sources.none { it === rv }) sources.add(rv) }
        } catch (_: Throwable) {}
        try {
            n.contentView?.let { rv -> if (sources.none { it === rv }) sources.add(rv) }
        } catch (_: Throwable) {}
        if (sources.isEmpty()) return Result(attempted = false, failed = false)

        val rawTexts = ArrayList<String>()
        val rawHints = ArrayList<String>()
        var anyOk = false
        for (rv in sources) {
            try {
                val parent = FrameLayout(context)
                val view = rv.apply(context, parent)
                if (view != null) {
                    anyOk = true
                    collect(view, rawTexts, rawHints)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "RemoteViews apply 실패: ${t.javaClass.simpleName} ${t.message}")
            }
        }
        val hints = rawHints.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return Result(
            texts = cleanLines(rawTexts),
            imageHints = hints,
            attempted = true,
            failed = !anyOk
        )
    }

    /** View 트리를 훑어 TextView 글자와 ImageView contentDescription·리소스 이름을 모은다. */
    fun collect(root: View?, outTexts: MutableList<String>, outHints: MutableList<String>) {
        if (root == null) return
        try {
            if (root.visibility != View.VISIBLE) return
            when (root) {
                is TextView -> {
                    val t = try { root.text?.toString() } catch (_: Throwable) { null }
                    if (!t.isNullOrBlank()) outTexts.add(t)
                }
                is ImageView -> {
                    val cd = try { root.contentDescription?.toString() } catch (_: Throwable) { null }
                    if (!cd.isNullOrBlank()) outHints.add(cd)
                    val entry = try {
                        val id = root.id
                        if (id != View.NO_ID) root.resources.getResourceEntryName(id) else null
                    } catch (_: Throwable) { null }
                    if (!entry.isNullOrBlank()) outHints.add(entry)
                }
            }
            if (root is ViewGroup) {
                for (i in 0 until root.childCount) collect(root.getChildAt(i), outTexts, outHints)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "View 순회 실패: ${t.javaClass.simpleName} ${t.message}")
        }
    }

    /** 보이는 글자 조각 정리 — 줄바꿈·과도 공백 접기, 빈 값·중복 제거, 상한 적용. (순수 함수) */
    fun cleanLines(raw: List<String>): List<String> {
        val out = ArrayList<String>()
        for (s in raw) {
            val cleaned = s.replace(Regex("[\\r\\n\\t]+"), " ").replace(Regex("[ ]{2,}"), " ").trim()
            if (cleaned.isEmpty()) continue
            val cut = if (cleaned.length > MAX_LINE_LEN) cleaned.substring(0, MAX_LINE_LEN) else cleaned
            if (out.none { it == cut }) out.add(cut)
            if (out.size >= MAX_LINES) break
        }
        return out
    }
}
