package com.rokid.hud.phone

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.abs

/**
 * v1.00 (#1 `v1.00-OPENFREEMAP-DUAL-ENGINE-01`) — **MapLibre 벡터지도(3D) 컨트롤러** (폰 전용).
 *
 * - OpenFreeMap `liberty`/`dark` 포크 스타일(`Balni-Day` / `Balni-Night`)을 assets 에서 읽어 `Style.Builder().fromJson`
 *   으로 적용한다. 스타일에는 3D 건물(`fill-extrusion`, `render_height`)이 들어 있다.
 * - 오버레이는 [MapRenderModelBuilder] 가 만든 **렌더러 중립 모델**([MapScreenModel])을 GeoJSON 소스로 옮겨 그린다:
 *   경로 케이싱/코어·도보 도트·교통 3색·방향 화살표(▲)·내 위치 화살표·장소 핀·출구/회전 마커·POI·건물 윤곽.
 * - 초기화 실패(네이티브 `.so` 없음 = 32비트, GL 없음)·스타일 로드 실패·오프라인 스타일 실패 시 [onFallback] 을 1회 호출하고
 *   호출부(MainActivity)가 **이번 세션 기존 OSM 으로 폴백**한다.
 * - 출처 표기: MapLibre `UiSettings` 출처 뷰 + MainActivity 의 고정 `© OpenFreeMap © OpenStreetMap` 라벨(이중 보장).
 * - 앰비언트 타일 캐시 상한 [MapEnginePolicy.AMBIENT_CACHE_MAX_BYTES] — 일반 지도 열람 캐시(대량 수집 아님).
 */
class VectorMapController(
    private val activity: Activity,
    private val container: FrameLayout,
    private val crashLog: (String, Throwable) -> Unit,
    private val onFallback: (VectorEngineFailure) -> Unit
) {
    private val tag = "VectorMap"
    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private var styleLoaded = false
    private var currentStyle: MapStyleKind? = null
    private var pendingStyle: MapStyleKind? = null
    private var pendingModel: MapScreenModel? = null
    private var pendingCamera: CameraSpec? = null
    private var resumed = false
    private var started = false
    private var fallbackFired = false
    private val styleJson = HashMap<MapStyleKind, String>()
    private var lastRouteSig = ""
    private var lastMarkerSig = ""
    private var lastPolygonSig = ""
    private var lastIdleSig = ""

    data class CameraSpec(
        val lat: Double,
        val lng: Double,
        val zoom: Double,
        val bearingDeg: Double,
        val tiltDeg: Double,
        val paddingTopPx: Int
    )

    fun isStarted(): Boolean = started && mapView != null
    fun isStyleLoaded(): Boolean = styleLoaded

    /** 벡터지도 시작 — MapLibre 초기화 + MapView 생성 + 생명주기 시작. 실패하면 false(폴백 콜백 1회). */
    fun start(style: MapStyleKind): Boolean {
        if (started && mapView != null) {
            applyStyle(style)
            return true
        }
        return try {
            MapLibre.getInstance(activity)
            val opts = MapLibreMapOptions()
                .attributionEnabled(true)
                .logoEnabled(false)
                .compassEnabled(false)
            val mv = MapView(activity, opts)
            mapView = mv
            container.addView(mv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            mv.onCreate(Bundle())
            mv.onStart()
            if (resumed) mv.onResume()
            started = true
            mv.addOnDidFailLoadingMapListener { msg ->
                fail(VectorEngineFailure.STYLE_LOAD_FAILED, IllegalStateException("MapLibre style load failed: $msg"))
            }
            mv.getMapAsync { m ->
                map = m
                try {
                    m.uiSettings.setAttributionEnabled(true)
                    m.uiSettings.setAttributionGravity(Gravity.BOTTOM or Gravity.START)
                    m.uiSettings.setCompassEnabled(false)
                    m.uiSettings.setLogoEnabled(false)
                    m.setMinZoomPreference(3.0)
                    m.setMaxZoomPreference(22.0)
                    m.setPrefetchesTiles(true)
                    // 앰비언트 타일 캐시 상한(150MB) — 일반 지도 열람 캐시만. 대량 사전 수집은 하지 않는다(OpenFreeMap 약관).
                    try {
                        org.maplibre.android.offline.OfflineManager.getInstance(activity)
                            .setMaximumAmbientCacheSize(MapEnginePolicy.AMBIENT_CACHE_MAX_BYTES, null)
                    } catch (_: Throwable) {}
                } catch (e: Throwable) {
                    crashLog("VectorMap.uiSettings", e)
                }
                pendingStyle?.let { applyStyle(it) }
            }
            pendingStyle = style
            true
        } catch (t: Throwable) {
            fail(VectorEngineFailure.INIT_FAILED, t)
            false
        }
    }

    /** 스타일 적용(같은 스타일이면 생략). MapView 가 아직 없으면 시작한다. */
    fun applyStyle(style: MapStyleKind) {
        val m = map
        if (m == null) {
            pendingStyle = style
            return
        }
        if (!MapEnginePolicy.shouldReloadStyle(currentStyle, style) && styleLoaded) return
        try {
            val json = loadStyleJson(style) ?: throw IllegalStateException("style asset missing: ${style.assetPath}")
            currentStyle = style
            styleLoaded = false
            lastRouteSig = ""; lastMarkerSig = ""; lastPolygonSig = ""; lastIdleSig = ""
            m.setStyle(Style.Builder().fromJson(json)) { loadedStyle ->
                try {
                    onStyleLoaded(loadedStyle)
                } catch (t: Throwable) {
                    fail(VectorEngineFailure.STYLE_LOAD_FAILED, t)
                }
            }
        } catch (t: Throwable) {
            fail(VectorEngineFailure.STYLE_LOAD_FAILED, t)
        }
    }

    private fun loadStyleJson(style: MapStyleKind): String? {
        styleJson[style]?.let { return it }
        val text = try {
            activity.assets.open(style.assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            crashLog("VectorMap.loadStyle", e)
            return null
        }
        styleJson[style] = text
        return text
    }

    private fun onStyleLoaded(style: Style) {
        addIcons(style)
        addSourcesAndLayers(style)
        styleLoaded = true
        // 스타일 로드 전에 들어온 마지막 모델·카메라를 즉시 반영
        pendingModel?.let { renderModel(it) }
        pendingCamera?.let { applyCamera(it) }
    }

    private fun addIcon(style: Style, name: String, bmp: Bitmap) {
        try {
            style.addImage(name, bmp)
        } catch (e: Throwable) {
            crashLog("VectorMap.addImage.$name", e)
        }
    }

    private fun addIcons(style: Style) {
        addIcon(style, "balni-user-arrow", makeUserArrowIcon())
        for (kind in POI_ICON_KINDS) addIcon(style, "balni-poi-$kind", makePoiIcon(kind))
    }

    private fun addSourcesAndLayers(style: Style) {
        val empty = "{\"type\":\"FeatureCollection\",\"features\":[]}"
        for ((id, _) in ROUTE_LAYERS) addSource(style, id, empty)
        for ((id, _) in POLYGON_LAYERS) addSource(style, id, empty)
        addSource(style, SRC_ARROWS, empty)
        addSource(style, SRC_IDLE, empty)
        addSource(style, SRC_MARKERS, empty)
        // 건물 윤곽(흐린 초록) → 주변 대형 건물(흐린 파랑) → 화살표 → 경로 → 내 위치·POI 순으로 위에 쌓는다
        style.addLayer(FillLayer(LAYER_OUTLINE_FILL, SRC_OUTLINE).withProperties(
            PropertyFactory.fillColor("rgba(0,230,118,0.20)")))
        style.addLayer(LineLayer(LAYER_OUTLINE_LINE, SRC_OUTLINE).withProperties(
            PropertyFactory.lineColor("#00E676"), PropertyFactory.lineWidth(1.5f)))
        style.addLayer(FillLayer(LAYER_NEARBY_FILL, SRC_NEARBY).withProperties(
            PropertyFactory.fillColor("rgba(66,165,245,0.08)")))
        style.addLayer(LineLayer(LAYER_NEARBY_LINE, SRC_NEARBY).withProperties(
            PropertyFactory.lineColor("rgba(66,165,245,0.40)"), PropertyFactory.lineWidth(1.5f)))
        style.addLayer(FillLayer(LAYER_ARROWS, SRC_ARROWS).withProperties(
            PropertyFactory.fillColor("#FFFFFF"), PropertyFactory.fillOutlineColor("#FFFFFF")))
        for ((id, cfg) in ROUTE_LAYERS) {
            val layer = LineLayer(id + "-layer", id).withProperties(
                PropertyFactory.lineColor(cfg.color),
                PropertyFactory.lineWidth(cfg.width),
                PropertyFactory.lineCap("round"),
                PropertyFactory.lineJoin("round")
            )
            if (cfg.dash != null) layer.withProperties(PropertyFactory.lineDasharray(cfg.dash))
            style.addLayer(layer)
        }
        style.addLayer(LineLayer(LAYER_IDLE, SRC_IDLE).withProperties(
            PropertyFactory.lineColor("#2F80ED"),
            PropertyFactory.lineWidth(4.5f),
            PropertyFactory.lineCap("round"),
            PropertyFactory.lineJoin("round")))
        style.addLayer(SymbolLayer(LAYER_MARKERS, SRC_MARKERS).withProperties(
            PropertyFactory.iconImage(Expression.get("icon")),
            PropertyFactory.iconRotate(Expression.get("hdg")),
            PropertyFactory.iconRotationAlignment("viewport"),
            PropertyFactory.iconPitchAlignment("viewport"),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconSize(0.9f),
            PropertyFactory.textField(Expression.get("label")),
            PropertyFactory.textSize(11f),
            PropertyFactory.textColor("#FFFFFF"),
            PropertyFactory.textHaloColor("#000000"),
            PropertyFactory.textHaloWidth(1.4f),
            PropertyFactory.textOffset(arrayOf(0f, 1.05f)),
            PropertyFactory.textAnchor("top"),
            PropertyFactory.textAllowOverlap(true),
            PropertyFactory.textIgnorePlacement(true),
            PropertyFactory.textFont(arrayOf("Noto Sans Regular"))
        ))
    }

    private fun addSource(style: Style, id: String, json: String) {
        try {
            style.addSource(GeoJsonSource(id, json))
        } catch (e: Throwable) {
            crashLog("VectorMap.addSource.$id", e)
        }
    }

    /** 카메라 이동 — 200ms 틱에서 호출. MapLibre 자체 렌더 스레드가 그린다(invalidate 불필요). */
    fun applyCamera(c: CameraSpec) {
        pendingCamera = c
        val m = map ?: return
        if (!styleLoaded) return
        try {
            val pos = CameraPosition.Builder()
                .target(LatLng(c.lat, c.lng))
                .zoom(c.zoom)
                .bearing(MapEnginePolicy.normalizeBearing(c.bearingDeg))
                .tilt(c.tiltDeg.coerceIn(0.0, MapEnginePolicy.TILT_MAX_DEG))
                // 내 위치를 화면 가운데보다 32% 아래에 두려면 위쪽 패딩을 오프셋의 2배로 준다(패딩 영역 중심이 이동)
                .padding(0.0, (c.paddingTopPx * 2).toDouble(), 0.0, 0.0)
                .build()
            m.moveCamera(CameraUpdateFactory.newCameraPosition(pos))
        } catch (t: Throwable) {
            crashLog("VectorMap.applyCamera", t)
        }
    }

    /** 경로·화살표·마커·윤곽 반영 — 변경 서명이 같으면 소스 갱신을 건너뛴다(5Hz 틱 부하 절감). */
    fun renderModel(model: MapScreenModel) {
        pendingModel = model
        if (!styleLoaded) return
        val m = map ?: return
        val style = m.style ?: return
        try {
            val routeSig = model.route.signature()
            if (routeSig != lastRouteSig) {
                lastRouteSig = routeSig
                for ((id, kind) in ROUTE_SOURCE_KINDS) {
                    setJson(style, id, MapRenderModelBuilder.featureCollectionLines(model.route, kind))
                }
                setJson(style, SRC_ARROWS, MapRenderModelBuilder.featureCollectionArrows(model.route))
            }
            val idleSig = model.idleRoute.joinToString(";") { "${it.lat},${it.lng}" }
            if (idleSig != lastIdleSig) {
                lastIdleSig = idleSig
                setJson(style, SRC_IDLE, MapRenderModelBuilder.featureCollectionIdleRoute(model.idleRoute))
            }
            // 내 위치 화살표 회전은 카메라 bearing 기준 상대각(viewport 정렬) — heading-up 이면 0(위)을 가리킨다
            val bearing = pendingCamera?.bearingDeg ?: 0.0
            val markers = ArrayList<MapMarker>()
            model.user?.let { u ->
                markers.add(u.copy(headingDeg = MapEnginePolicy.normalizeBearing(u.headingDeg - bearing)))
            }
            markers.addAll(model.markers)
            val markerSig = MapRenderModelBuilder.featureCollectionMarkers(markers)
            if (markerSig != lastMarkerSig) {
                lastMarkerSig = markerSig
                setJson(style, SRC_MARKERS, markerSig)
            }
            val polySig = MapRenderModelBuilder.featureCollectionPolygons(model.polygons)
            if (polySig != lastPolygonSig) {
                lastPolygonSig = polySig
                setJson(style, SRC_OUTLINE, MapRenderModelBuilder.featureCollectionPolygons(model.polygons.filter { it.kind == "outline" }))
                setJson(style, SRC_NEARBY, MapRenderModelBuilder.featureCollectionPolygons(model.polygons.filter { it.kind == "nearby" }))
            }
        } catch (t: Throwable) {
            crashLog("VectorMap.renderModel", t)
        }
    }

    private fun setJson(style: Style, sourceId: String, json: String) {
        try {
            val src = style.getSourceAs<GeoJsonSource>(sourceId) ?: return
            src.setGeoJson(json)
        } catch (t: Throwable) {
            crashLog("VectorMap.setJson.$sourceId", t)
        }
    }

    fun onResume() {
        resumed = true
        try { if (started) mapView?.onResume() } catch (e: Throwable) { crashLog("VectorMap.onResume", e) }
    }

    fun onPause() {
        resumed = false
        try { if (started) mapView?.onPause() } catch (e: Throwable) { crashLog("VectorMap.onPause", e) }
    }

    fun onStart() {
        try { if (started) mapView?.onStart() } catch (e: Throwable) { crashLog("VectorMap.onStart", e) }
    }

    fun onStop() {
        try { if (started) mapView?.onStop() } catch (e: Throwable) { crashLog("VectorMap.onStop", e) }
    }

    fun onLowMemory() {
        try { if (started) mapView?.onLowMemory() } catch (_: Throwable) {}
    }

    fun onSaveInstanceState(outState: Bundle) {
        try { if (started) mapView?.onSaveInstanceState(outState) } catch (_: Throwable) {}
    }

    /** 벡터 뷰를 내린다(OSM 폴백 또는 설정에서 엔진을 OSM 으로 되돌릴 때) — 다음에 벡터를 고르면 새로 만든다. */
    fun destroy() {
        try { mapView?.let { it.onPause(); it.onStop(); it.onDestroy() } } catch (e: Throwable) { crashLog("VectorMap.destroy", e) }
        try { mapView?.let { container.removeView(it) } } catch (_: Throwable) {}
        mapView = null
        map = null
        started = false
        resumed = false
        styleLoaded = false
        currentStyle = null
        pendingStyle = null
        pendingModel = null
        pendingCamera = null
        lastRouteSig = ""; lastMarkerSig = ""; lastPolygonSig = ""; lastIdleSig = ""
    }

    fun onDestroy() {
        destroy()
    }

    private fun fail(reason: VectorEngineFailure, t: Throwable) {
        if (fallbackFired) return
        fallbackFired = true
        Log.e(tag, "vector map fallback: ${reason.code} — ${t.javaClass.simpleName}: ${t.message}")
        try { crashLog("VectorMap.${reason.code}", t) } catch (_: Throwable) {}
        try { onFallback(reason) } catch (_: Throwable) {}
    }

    // ── 아이콘(간단한 벡터 그림 — osmdroid 마커 그림과 같은 색 체계) ─────────────

    private fun dp(v: Float): Float = v * activity.resources.displayMetrics.density

    private fun makeUserArrowIcon(): Bitmap {
        val size = dp(34f).toInt().coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size / 2f; val cy = size / 2f
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(cx, cy, size * 0.46f, p)
        p.color = Color.parseColor("#1E88E5")
        c.drawCircle(cx, cy, size * 0.36f, p)
        // 위를 가리키는 흰 콘(화살표 머리)
        p.color = Color.WHITE
        val path = Path()
        path.moveTo(cx, cy - size * 0.30f)
        path.lineTo(cx + size * 0.20f, cy + size * 0.24f)
        path.lineTo(cx, cy + size * 0.12f)
        path.lineTo(cx - size * 0.20f, cy + size * 0.24f)
        path.close()
        c.drawPath(path, p)
        return bmp
    }

    private fun makePoiIcon(kind: String): Bitmap {
        val size = dp(22f).toInt().coerceAtLeast(36)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size / 2f; val cy = size / 2f
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(cx, cy, size * 0.46f, p)
        p.color = when (kind) {
            "transit_bus" -> Color.parseColor("#2E7D32")
            "transit_subway", "poi_subway", "poi_apartment" -> Color.parseColor("#1E88E5")
            "poi_gov" -> Color.parseColor("#2E7D32")
            "place" -> Color.parseColor("#D32F2F")
            "exit" -> Color.parseColor("#EF6C00")
            "turn" -> Color.parseColor("#6A1B9A")
            else -> Color.parseColor("#37474F")
        }
        c.drawCircle(cx, cy, size * 0.20f, p)
        if (kind == "place") {
            // 핀 꼬리
            val path = Path()
            path.moveTo(cx, cy + size * 0.42f)
            path.lineTo(cx - size * 0.14f, cy + size * 0.08f)
            path.lineTo(cx + size * 0.14f, cy + size * 0.08f)
            path.close()
            c.drawPath(path, p)
        }
        return bmp
    }

    private data class RouteLayerCfg(val color: String, val width: Float, val dash: Array<Float>? = null)

    companion object {
        const val SRC_OUTLINE = "balni-outline"
        const val SRC_NEARBY = "balni-nearby"
        const val LAYER_OUTLINE_FILL = "balni-outline-fill"
        const val LAYER_OUTLINE_LINE = "balni-outline-line"
        const val LAYER_NEARBY_FILL = "balni-nearby-fill"
        const val LAYER_NEARBY_LINE = "balni-nearby-line"
        const val SRC_ARROWS = "balni-arrows"
        const val LAYER_ARROWS = "balni-arrows-layer"
        const val SRC_IDLE = "balni-idle-route"
        const val LAYER_IDLE = "balni-idle-route-layer"
        const val SRC_MARKERS = "balni-markers"
        const val LAYER_MARKERS = "balni-markers-layer"

        /** GeoJSON 소스 id = 레이어 id + "-src" 규칙 — [ROUTE_LAYERS] 키가 곧 소스 id 다. */
        private val ROUTE_LAYERS: List<Pair<String, RouteLayerCfg>> = listOf(
            "balni-route-casing" to RouteLayerCfg("#08254A", 9.5f),
            "balni-route-core" to RouteLayerCfg("#1E88E5", 5.5f),
            "balni-route-walk" to RouteLayerCfg("#2B7BFF", 4.5f, arrayOf(0.1f, 2.2f)),
            "balni-traffic-slow" to RouteLayerCfg("#FFB300", 7.0f),
            "balni-traffic-delay" to RouteLayerCfg("#FB8C00", 7.0f),
            "balni-traffic-jam" to RouteLayerCfg("#E53935", 7.0f)
        )

        private val ROUTE_SOURCE_KINDS: List<Pair<String, MapLineKind>> = listOf(
            "balni-route-casing" to MapLineKind.ROUTE_CASING,
            "balni-route-core" to MapLineKind.ROUTE_CORE,
            "balni-route-walk" to MapLineKind.WALK_DOT,
            "balni-traffic-slow" to MapLineKind.TRAFFIC_SLOW,
            "balni-traffic-delay" to MapLineKind.TRAFFIC_DELAY,
            "balni-traffic-jam" to MapLineKind.TRAFFIC_JAM
        )

        private val POLYGON_LAYERS: List<Pair<String, String>> = listOf(SRC_OUTLINE to "outline", SRC_NEARBY to "nearby")

        private val POI_ICON_KINDS: List<String> = listOf(
            "transit_bus", "transit_subway", "poi_subway", "poi_gov", "poi_apartment",
            "poi_landmark", "place", "exit", "turn"
        )
    }
}
