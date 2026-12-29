package com.rokid.hud.phone

import android.content.Context
import java.util.Locale
import kotlin.math.roundToInt

/**
 * v3.9: **고속도로 톨게이트 요금 안내 — 차종 구분(전기차 등 친환경차 ↔ 내연기관차)**.
 *
 * 사용자 지시(2026-12-18): *"톨게이트 요금은 내연기관차,전기차등 친환경차 구분으로 선택하게 만들어줘"*
 *
 * 감면율(2026년 기준, 유료도로법 시행령 제8조·한국도로공사 안내):
 *  - 전기·수소차(친환경차): **2026년 30% 감면** (2025년 40% → 2026년 30% → 2027년 20%)
 *  - 경차(1,000cc 미만): **50% 감면** (기한 없음)
 *  - 일반 1종 승용(내연기관차): 감면 없음
 *  - 화물·승객(2~3종): 1종 대비 차종 계수 약 1.25배(2종 ~1.2배·3종 ~1.25배 평균)
 *  감면이 겹치면 가장 높은 감면율 하나만 적용한다(시행령 제8조제3항).
 */
/**
 * v6.7 (5): 통행료 값의 출처 — 실제 요금(TMAP 경로 `totalFare`)과 거리 추정치를 구분한다.
 * 추정치를 실제 요금처럼 말하지 않고 `예상 요금 · 출처 미확인` 꼬리표를 붙인다.
 */
enum class TollFareSource(val key: String, val label: String) {
    /** 경로 API 가 준 실제 통행료(1종 승용 기준) */
    TMAP_ROUTE("tmap", "경로 요금"),
    /** 고속도로 주행거리 × 43원/km 로 추정한 값 — 출처 미확인 */
    DISTANCE_ESTIMATE("estimate", "예상 요금 · 출처 미확인"),
    /** 요금 없음 */
    NONE("none", "");

    companion object {
        fun fromKey(key: String?): TollFareSource =
            entries.firstOrNull { it.key == key?.trim()?.lowercase() } ?: NONE
    }
}

enum class VehicleClass(
    val key: String,
    /** 설정 화면 선택지 라벨 — 내연기관차 ↔ 친환경차 구분이 한눈에 보이게. */
    val optionLabel: String,
    /** TTS 안내에 쓰는 차종 이름 (`전기차 기준`, `내연기관차 기준` …). */
    val speechLabel: String,
    /** 통행료 감면율(0~1). */
    val discountRate: Double,
    /** 1종 승용 기준 대비 차종 계수. */
    val classFactor: Double
) {
    ECO_EV(
        key = "eco_ev",
        optionLabel = "친환경차 (전기·수소차 · 모델 Y)",
        speechLabel = "전기차",
        discountRate = 0.30,
        classFactor = 1.0
    ),
    GENERAL_1(
        key = "general_1",
        optionLabel = "내연기관차 (일반 1종 승용)",
        speechLabel = "내연기관차",
        discountRate = 0.0,
        classFactor = 1.0
    ),
    COMPACT(
        key = "compact",
        optionLabel = "경차 (1,000cc 미만)",
        speechLabel = "경차",
        discountRate = 0.50,
        classFactor = 1.0
    ),
    HEAVY_2_3(
        key = "heavy_2_3",
        optionLabel = "화물·승합 (2~3종)",
        speechLabel = "화물·승합차",
        discountRate = 0.0,
        classFactor = 1.25
    );

    companion object {
        /** 기본값 — 모델 Y 전기차(친환경차, 2026년 30% 감면). */
        val DEFAULT: VehicleClass = ECO_EV

        fun fromKey(key: String?): VehicleClass =
            entries.firstOrNull { it.key == key } ?: DEFAULT

        /** 설정 화면 Spinner 에 넣는 순서(선택지 라벨). */
        val optionLabels: List<String> get() = entries.map { it.optionLabel }
    }
}

object TollFarePolicy {

    /** 2026년 친환경차(전기·수소) 감면율 — 유료도로법 시행령 제8조. */
    const val ECO_DISCOUNT_RATE_2026 = 0.30
    /** 경차 감면율 — 50%. */
    const val COMPACT_DISCOUNT_RATE = 0.50
    /** 2~3종 화물·승합 평균 차종 계수(1종 대비). */
    const val HEAVY_CLASS_FACTOR = 1.25
    /** 1종 승용 평균 편도 요금(원/km) — TMAP totalFare 가 없을 때 고속도로 거리로 추정하는 값. */
    const val DEFAULT_WON_PER_KM = 43.0

    /** 통행료는 100원 단위로 낸다 — 가장 가까운 100원으로 맞춘다. */
    fun roundTo100(won: Double): Int {
        if (!won.isFinite() || won <= 0.0) return 0
        return ((won / 100.0).roundToInt().coerceAtLeast(1)) * 100
    }

    /**
     * 1종 승용 기준 요금(원) → 선택한 차종의 예상 통행료(원).
     * 감면이 겹치지 않도록 차종별로 감면율 하나만 적용한다.
     */
    fun discountedWon(baseFirstClassWon: Int, vehicle: VehicleClass): Int {
        if (baseFirstClassWon <= 0) return 0
        val raw = baseFirstClassWon * vehicle.classFactor * (1.0 - vehicle.discountRate)
        return roundTo100(raw)
    }

    /** 고속도로 주행 거리(m)로 1종 기준 통행료를 추정한다(TMAP totalFare 가 없을 때). */
    fun estimateBaseFareWon(highwayMeters: Double): Int {
        if (!highwayMeters.isFinite() || highwayMeters <= 0.0) return 0
        return roundTo100(highwayMeters / 1000.0 * DEFAULT_WON_PER_KM)
    }

    /** 천 단위 쉼표 — `2,100`. */
    fun formatWon(won: Int): String = String.format(Locale.US, "%,d", won)

    /**
     * 톨게이트 전방 안내 음성 —
     * `"전방 인천톨게이트입니다. 전기차 기준 통행료는 약 2,100원입니다."`
     * (brief 예: `"전방 ○○톨게이트입니다. 모델Y 전기차 기준 통행료는 약 ○,○○○원입니다."`)
     */
    fun speech(gateName: String, vehicle: VehicleClass, fareWon: Int): String {
        val name = normalizeGateName(gateName)
        if (fareWon <= 0) return "전방 ${name}입니다."
        return "전방 ${name}입니다. ${vehicle.speechLabel} 기준 통행료는 약 ${formatWon(fareWon)}원입니다."
    }

    /** 폰·안경 HUD 한 줄 — `"인천톨게이트 · 전기차 약 2,100원"`. */
    fun displayText(gateName: String, vehicle: VehicleClass, fareWon: Int, distM: Int = -1): String {
        val name = normalizeGateName(gateName)
        val fee = if (fareWon > 0) "${vehicle.speechLabel} 약 ${formatWon(fareWon)}원" else "요금 확인 중"
        val dist = if (distM >= 0) " · ${if (distM >= 1000) "${distM / 1000}km" else "${distM}m"} 전" else ""
        return "$name · $fee$dist"
    }

    /** v6.7 (5): 출처 꼬리표 — 실제 요금이면 `경로 요금`, 추정이면 `예상 요금 · 출처 미확인`. */
    fun sourceTag(source: TollFareSource): String = when (source) {
        TollFareSource.TMAP_ROUTE -> "경로 요금"
        TollFareSource.DISTANCE_ESTIMATE -> "예상 요금 · 출처 미확인"
        TollFareSource.NONE -> ""
    }

    /**
     * v6.7 (5): 출처를 구분한 TTS 문장.
     *  - 실제 경로 요금: 기존 문장 그대로
     *  - 거리 추정: `… 약 2,100원입니다. 예상 요금이며 출처는 확인되지 않았습니다.`
     */
    fun speechWithSource(gateName: String, vehicle: VehicleClass, fareWon: Int, source: TollFareSource): String {
        val base = speech(gateName, vehicle, fareWon)
        if (fareWon <= 0) return base
        return when (source) {
            TollFareSource.DISTANCE_ESTIMATE -> "$base 예상 요금이며 출처는 확인되지 않았습니다."
            else -> base
        }
    }

    /**
     * v6.7 (5): 출처를 구분한 폰·안경 HUD 한 줄.
     *  - 추정: `인천톨게이트 · 전기차 약 2,100원 (예상 요금 · 출처 미확인) · 420m 전`
     *  - 실제: `인천톨게이트 · 전기차 약 2,100원 (경로 요금) · 420m 전`
     * 기존 [displayText] 는 같은 형식(꼬리표 없음)을 유지한다.
     */
    fun displayTextWithSource(
        gateName: String,
        vehicle: VehicleClass,
        fareWon: Int,
        distM: Int = -1,
        source: TollFareSource = TollFareSource.DISTANCE_ESTIMATE
    ): String {
        val base = displayText(gateName, vehicle, fareWon, distM)
        if (fareWon <= 0) return base
        val tag = sourceTag(source)
        if (tag.isEmpty()) return base
        return if (distM >= 0) {
            val dist = if (distM >= 1000) "${distM / 1000}km" else "${distM}m"
            val head = base.removeSuffix(" · ${dist} 전")
            "$head ($tag) · ${dist} 전"
        } else "$base ($tag)"
    }

    /** v0.89 (#7): 거리 말머리 — `500미터` · `1킬로미터` (100m 단위 반올림) */
    fun distanceHead(distM: Int): String {
        val d = distM.coerceAtLeast(0)
        return if (d >= 1000) "${d / 1000}킬로미터" else "${(d / 100) * 100}미터"
    }

    /**
     * v0.89 (#7 TOLL-VOICE-NOT-NOTICE-01): 1단계(≈500m) — 거리 말머리 + 요금.
     * 예: `500미터 앞 인천톨게이트가 있습니다. 전기차 기준 통행료는 약 2,100원입니다.`
     */
    fun stage1Speech(distM: Int, gateName: String, vehicle: VehicleClass, fareWon: Int, source: TollFareSource): String {
        val name = normalizeGateName(gateName)
        val head = "${distanceHead(distM)} 앞 ${name}가 있습니다."
        if (fareWon <= 0) return head
        val fee = "${vehicle.speechLabel} 기준 통행료는 약 ${formatWon(fareWon)}원입니다."
        val src = if (source == TollFareSource.DISTANCE_ESTIMATE) " 예상 요금입니다." else ""
        return "$head $fee$src"
    }

    /**
     * v0.89 (#7): 2단계(≈200m) — 하이패스·서행.
     * 예: `200미터 앞 인천톨게이트입니다. 하이패스 차로를 확인하고 30킬로 이하로 서행하세요.`
     */
    fun stage2Speech(distM: Int, gateName: String): String {
        val name = normalizeGateName(gateName)
        return "${distanceHead(distM)} 앞 ${name}입니다. " + com.rokid.hud.shared.guide.TollgateCuePolicy.speechCue()
    }

    /** `인천요금소`·`인천 톨게이트` → `인천톨게이트` 처럼 통일한다. */
    fun normalizeGateName(raw: String): String {
        var n = raw.trim().trim('"', '\'')
        if (n.isBlank()) return "톨게이트"
        n = n.replace("영업소", "톨게이트").replace("요금소", "톨게이트")
        if (!n.contains("톨게이트") && !n.contains("TG", ignoreCase = true) && !n.contains("IC", ignoreCase = true)) {
            n = "${n}톨게이트"
        }
        return n
    }
}

/**
 * v3.9: 내 차종 저장 — `EncryptedSharedPreferences`(v3.3 [SecurePrefsFactory])에 보관한다.
 * JVM 테스트에서는 [KeyValueStore] 를 직접 넣어 저장·복원을 검증한다.
 */
object VehicleClassStore {
    const val KEY_VEHICLE_CLASS = "vehicle_class"

    fun load(store: KeyValueStore): VehicleClass =
        VehicleClass.fromKey(store.getString(KEY_VEHICLE_CLASS, VehicleClass.DEFAULT.key))

    fun save(store: KeyValueStore, vehicle: VehicleClass) {
        store.putString(KEY_VEHICLE_CLASS, vehicle.key)
    }

    fun load(context: Context): VehicleClass = load(SecurePrefsFactory.getOrCreate(context))

    fun save(context: Context, vehicle: VehicleClass) = save(SecurePrefsFactory.getOrCreate(context), vehicle)
}
