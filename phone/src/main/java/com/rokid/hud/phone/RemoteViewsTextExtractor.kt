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
import java.lang.reflect.Field
import java.util.IdentityHashMap
import java.util.Locale

/**
 * v6.6 → v6.6.1: 순정 내비(네이버지도 등)의 **커스텀 RemoteViews 알림**에서 화면에 보이는 글자와
 * 아이콘 힌트(회전 방향)를 안전하게 꺼내는 도우미.
 *
 * v6.6 실기기에서 `EXTRA 17자 / RV 0줄 · 파싱 FAIL (패턴 미일치)` 가 나왔다 — 앱 컨텍스트로
 * 다른 앱(네이버지도)의 RemoteViews 를 `apply()` 하면 삼성 One UI·Android 12+ 의 테마/리소스
 * 해석에서 0줄이 될 수 있어, **인플레이션 없이 `mActions` 만 읽는 Layer 1**을 먼저 쓰고
 * **패키지 컨텍스트 `apply()` 는 Layer 2 폴백**으로 내렸다.
 *
 * - **검사 대상 3뷰**: `bigContentView` · `contentView` · `headsUpContentView` (같은 객체는 한 번만).
 * - **Layer 1 — `mActions` 리플렉션**(인플레이션 없음): 각 액션의 `methodName`·`value`·`viewId`·`type`
 *   을 읽어 `setText` → 글자, `setContentDescription` → 힌트, `setImageResource`/`setImageViewResource`
 *   → `packageContext.resources.getResourceEntryName(resId)` 로 푼 리소스 이름을 힌트로(예:
 *   `ic_navi_turn_left` → `left`). `ViewGroupAction.mNestedViews` 같은 중첩 RemoteViews 도 따라 들어간다.
 *   숨김 API 차단·변종 OS 로 실패하면 예외 클래스 이름만 `reflectError` 에 남기고 크래시 0.
 * - **Layer 2 — `apply()` 폴백**: Layer 1 에서 글자를 못 얻었을 때만
 *   `createPackageContext(pkg, CONTEXT_IGNORE_SECURITY)` 컨텍스트로 `apply()` 해서
 *   `TextView` 글자 · `ImageView` `contentDescription` · 리소스 이름을 모은다
 *   (패키지 컨텍스트 실패 시 앱 컨텍스트로 한 번 더). 예외는 클래스 이름만 `applyError` 에 남긴다.
 * - 구조 진단(`hasContentView`·`hasBigContentView`·`hasHeadsUpContentView`·`actionsCount`·
 *   `applyError`·`reflectError`)를 함께 돌려준다 — 원문·개인정보 없음.
 * - 접근성 서비스·화면 캡처 없음 — 알림으로 받은 RemoteViews 객체만 펼쳐 본다.
 */
object RemoteViewsTextExtractor {
    private const val TAG = "RvTextExtractor"

    /** 한 알림에서 읽는 최대 글자 조각 수(방어 상한). */
    const val MAX_LINES = 24
    /** 조각 하나의 최대 길이(방어 상한). */
    const val MAX_LINE_LEN = 120
    private const val MAX_REFLECT_DEPTH = 3
    private const val MAX_ACTIONS_PER_VIEW = 300
    private const val MAX_NESTED_VIEWS = 16

    /** v6.6.1: 글자로 취급하는 ReflectionAction 메서드 이름(소문자). */
    private val TEXT_METHODS = setOf(
        "settext", "setcontenttitle", "setcontenttext", "setcontentinfo", "settitle", "setsubtitle"
    )

    data class Result(
        val texts: List<String> = emptyList(),
        val imageHints: List<String> = emptyList(),
        val attempted: Boolean = false,
        val failed: Boolean = false,
        // v6.6.1: 구조 진단(원문·개인정보 없음)
        val hasContentView: Boolean = false,
        val hasBigContentView: Boolean = false,
        val hasHeadsUpContentView: Boolean = false,
        /** 모든 소스 RemoteViews 의 `mActions` 개수 합 — 리플렉션이 막혔거나 볼 뷰가 없으면 -1. */
        val actionsCount: Int = -1,
        /** apply() 가 던진 예외의 짧은 클래스 이름(없으면 빈 문자열). */
        val applyError: String = "",
        /** mActions 리플렉션이 던진 예외의 짧은 클래스 이름(없으면 빈 문자열). */
        val reflectError: String = ""
    ) {
        val iconHint: String get() = imageHints.joinToString(" ")
        val lineCount: Int get() = texts.size
        /** 시도했는데 글자·힌트 모두 0 — 진단에 `RV실패` 로 표시. */
        val rvFailed: Boolean get() = attempted && failed && texts.isEmpty()
    }

    /** v6.6.1: ReflectionAction 하나에서 뽑은 조각 — 글자·힌트. (순수 데이터) */
    data class ActionPiece(
        val texts: List<String> = emptyList(),
        val hints: List<String> = emptyList()
    )

    /**
     * 알림의 `bigContentView` · `contentView` · `headsUpContentView` 에서 글자와 아이콘 힌트를 꺼낸다.
     *
     * @param packageName 알림을 올린 앱 패키지(없으면 각 RemoteViews 의 `packageName` 사용).
     */
    fun extract(context: Context, notification: Notification?, packageName: String? = null): Result {
        val n = notification ?: return Result()
        val sources = ArrayList<RemoteViews>(3)
        var cv = false
        var bcv = false
        var hv = false
        try {
            n.bigContentView?.let { rv -> bcv = true; if (sources.none { it === rv }) sources.add(rv) }
        } catch (_: Throwable) {}
        try {
            n.contentView?.let { rv -> cv = true; if (sources.none { it === rv }) sources.add(rv) }
        } catch (_: Throwable) {}
        try {
            n.headsUpContentView?.let { rv -> hv = true; if (sources.none { it === rv }) sources.add(rv) }
        } catch (_: Throwable) {}
        if (sources.isEmpty()) {
            return Result(
                attempted = false, failed = false,
                hasContentView = cv, hasBigContentView = bcv, hasHeadsUpContentView = hv
            )
        }

        val rawTexts = ArrayList<String>()
        val rawHints = ArrayList<String>()
        var applyError = ""
        var reflectError = ""
        var reflectOkAny = false
        var actionsTotal = 0

        // 패키지 컨텍스트 캐시 — 실패하면 앱 컨텍스트로 폴백
        val ctxCache = HashMap<String, Context>()
        fun targetCtx(pkg: String): Context {
            if (pkg.isEmpty()) return context
            return ctxCache.getOrPut(pkg) {
                try {
                    context.createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY)
                } catch (t: Throwable) {
                    Log.w(TAG, "createPackageContext 실패($pkg): ${t.javaClass.simpleName}")
                    context
                }
            }
        }
        fun resolverFor(pkg: String): (Int) -> String? {
            val ctx = targetCtx(pkg)
            return { id ->
                try {
                    if (id > 0) ctx.resources.getResourceEntryName(id) else null
                } catch (_: Throwable) {
                    null
                }
            }
        }

        // ── Layer 1: mActions 리플렉션 (인플레이션 없음) ─────────────────────────
        val visited = IdentityHashMap<RemoteViews, Boolean>()
        var nestedBudget = MAX_NESTED_VIEWS
        fun scanActions(rv: RemoteViews, depth: Int) {
            if (depth > MAX_REFLECT_DEPTH || nestedBudget <= 0) return
            if (visited.put(rv, true) != null) return
            nestedBudget--
            val pkg = try { rv.getPackage() ?: "" } catch (_: Throwable) { "" }
            val resName = resolverFor(pkg)
            try {
                val list = readActionsField(rv)
                reflectOkAny = true
                var count = 0
                for (a in list) {
                    if (a == null) continue
                    if (count >= MAX_ACTIONS_PER_VIEW) break
                    count++
                    actionsTotal++
                    // ViewGroupAction.mNestedViews 같은 중첩 RemoteViews 도 따라 들어간다
                    for (child in readNestedViews(a)) scanActions(child, depth + 1)
                    val piece = actionToPiece(a, resName)
                    if (piece.texts.isNotEmpty()) rawTexts.addAll(piece.texts)
                    if (piece.hints.isNotEmpty()) rawHints.addAll(piece.hints)
                }
            } catch (t: Throwable) {
                if (reflectError.isEmpty()) reflectError = t.javaClass.simpleName
                Log.w(TAG, "mActions 리플렉션 실패: ${t.javaClass.simpleName} ${t.message}")
            }
        }
        for (rv in sources) scanActions(rv, 0)

        // ── Layer 2: apply() 폴백 — Layer 1 에서 글자를 못 얻었을 때만 ─────────────
        if (rawTexts.isEmpty()) {
            for (rv in sources) {
                val rvPkg = try { rv.getPackage() ?: "" } catch (_: Throwable) { "" }
                val pkgs = buildList {
                    if (rvPkg.isNotBlank()) add(rvPkg)
                    if (!packageName.isNullOrBlank() && packageName != rvPkg) add(packageName)
                }
                var applied = false
                for (p in pkgs) {
                    try {
                        val tc = targetCtx(p)
                        val view = rv.apply(tc, FrameLayout(tc))
                        if (view != null) {
                            applied = true
                            collect(view, rawTexts, rawHints)
                            break
                        }
                    } catch (t: Throwable) {
                        if (applyError.isEmpty()) applyError = t.javaClass.simpleName
                        Log.w(TAG, "RemoteViews apply 실패($p): ${t.javaClass.simpleName} ${t.message}")
                    }
                }
                if (!applied) {
                    // 마지막으로 앱 컨텍스트로 한 번 더(패키지 컨텍스트를 못 만든 경우 대비)
                    try {
                        val view = rv.apply(context, FrameLayout(context))
                        if (view != null) collect(view, rawTexts, rawHints)
                    } catch (t: Throwable) {
                        if (applyError.isEmpty()) applyError = t.javaClass.simpleName
                        Log.w(TAG, "RemoteViews apply 실패(appCtx): ${t.javaClass.simpleName} ${t.message}")
                    }
                }
            }
        }

        val hints = rawHints.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val cleaned = cleanLines(rawTexts)
        val failed = cleaned.isEmpty() && hints.isEmpty()
        return Result(
            texts = cleaned,
            imageHints = hints,
            attempted = true,
            failed = failed,
            hasContentView = cv,
            hasBigContentView = bcv,
            hasHeadsUpContentView = hv,
            actionsCount = if (reflectOkAny) actionsTotal else -1,
            applyError = applyError,
            reflectError = reflectError
        )
    }

    /** v6.6.1: RemoteViews 의 비공개 `mActions` 리스트를 읽는다(숨김 API 차단 시 예외를 그대로 던짐). */
    private fun readActionsField(rv: RemoteViews): List<*> {
        val f = rv.javaClass.getDeclaredField("mActions")
        f.isAccessible = true
        val v = f.get(rv)
        return if (v is List<*>) v else emptyList<Any>()
    }

    /** v6.6.1: 액션 안에 들어 있는 중첩 RemoteViews(ViewGroupAction.mNestedViews 등)를 모은다. */
    internal fun readNestedViews(action: Any): List<RemoteViews> {
        val out = ArrayList<RemoteViews>(2)
        try {
            val cls = action.javaClass
            for (name in arrayOf("mNestedViews", "mRemoteViews", "nestedViews", "remoteViews")) {
                val f = findField(cls, name) ?: continue
                try {
                    f.isAccessible = true
                    when (val v = f.get(action)) {
                        is RemoteViews -> out.add(v)
                        is List<*> -> for (e in v) if (e is RemoteViews) out.add(e)
                    }
                } catch (_: Throwable) {}
            }
            val vf = findField(cls, "value")
            if (vf != null) {
                try {
                    vf.isAccessible = true
                    (vf.get(action) as? RemoteViews)?.let { out.add(it) }
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
        return out
    }

    /**
     * v6.6.1: `ReflectionAction` 하나(리플렉션으로 필드를 읽은 아무 객체)에서 글자·힌트 조각을 만든다.
     * `methodName` · `value` · `viewId` · `type` 필드를 읽는다(없는 필드는 건너뜀).
     */
    internal fun actionToPiece(action: Any, resName: ((Int) -> String?)? = null): ActionPiece {
        val cls = action.javaClass
        val methodName = readString(cls, action, "methodName") ?: readString(cls, action, "mMethodName")
        val value = readObject(cls, action, "value") ?: readObject(cls, action, "mValue")
        val viewId = readInt(cls, action, "viewId", -1).let { if (it >= 0) it else readInt(cls, action, "mViewId", -1) }
        readInt(cls, action, "type", -1) // 변종 대비 — 값 타입은 value 의 실제 타입으로 판별한다
        return parseActionTuple(methodName, value, viewId, resName)
    }

    /**
     * v6.6.1: RemoteViews `ReflectionAction` 의 (메서드 이름, 값, 뷰 id)에서 글자·힌트를 뽑는 **순수 함수**.
     *
     * - `setText`·`setContentTitle`·`setContentText`·`setContentInfo`·`setTitle`·`setSubtitle`
     *   + `CharSequence`/`String` 값 → 글자
     * - `setContentDescription` + `CharSequence`/`String` 값 → 힌트(예: `좌회전 아이콘`)
     * - `setImageResource`·`setImageViewResource` + `Int` 리소스 id → [resName] 으로 푼 리소스 이름을
     *   힌트로(예: `ic_navi_turn_left` → `left`). 리소스 이름을 못 풀면 viewId 의 리소스 이름으로 대신한다.
     * - 그 밖의 액션(`setVisibility`·`setProgressBar`·클릭 응답 등)은 빈 결과.
     */
    fun parseActionTuple(
        methodName: String?,
        value: Any?,
        viewId: Int = -1,
        resName: ((Int) -> String?)? = null
    ): ActionPiece {
        val m = methodName?.trim().orEmpty()
        val textValue = when (value) {
            is CharSequence -> value.toString()
            is String -> value
            else -> null
        }
        // methodName 이 빈 변종이라도 CharSequence 값이면 글자로 본다
        if (m.isEmpty()) {
            val t = textValue?.trim().orEmpty()
            return if (t.isNotEmpty()) ActionPiece(texts = listOf(t)) else ActionPiece()
        }
        val method = m.lowercase(Locale.ROOT)
        // 글자
        if (textValue != null && method in TEXT_METHODS) {
            val t = textValue.trim()
            if (t.isNotEmpty()) return ActionPiece(texts = listOf(t))
        }
        // 내용 설명(예: "좌회전 아이콘")
        if (textValue != null && method.contains("contentdescription")) {
            val t = textValue.trim()
            if (t.isNotEmpty()) return ActionPiece(hints = listOf(t))
        }
        // 이미지 리소스 → 리소스 이름으로 방향 힌트
        if (method.contains("imageresource") || method.contains("imageviewresource")) {
            val hints = ArrayList<String>(2)
            val id = (value as? Int) ?: -1
            if (id > 0) resName?.invoke(id)?.trim()?.takeIf { it.isNotEmpty() }?.let { hints.add(it) }
            if (hints.isEmpty() && viewId > 0) {
                resName?.invoke(viewId)?.trim()?.takeIf { it.isNotEmpty() }?.let { hints.add(it) }
            }
            if (hints.isNotEmpty()) return ActionPiece(hints = hints)
        }
        return ActionPiece()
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

    // ── 리플렉션 필드 읽기 도우미 (실패는 조용히 null) ────────────────────────────

    private fun findField(cls: Class<*>, name: String): Field? {
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            try {
                return c.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
            } catch (_: Throwable) {
                return null
            }
            c = c.superclass
        }
        return null
    }

    private fun readObject(cls: Class<*>, target: Any, name: String): Any? {
        val f = findField(cls, name) ?: return null
        return try {
            f.isAccessible = true
            f.get(target)
        } catch (_: Throwable) {
            null
        }
    }

    private fun readString(cls: Class<*>, target: Any, name: String): String? =
        readObject(cls, target, name) as? String

    private fun readInt(cls: Class<*>, target: Any, name: String, default: Int): Int =
        (readObject(cls, target, name) as? Int) ?: default
}
