package com.rokid.hud.glasses

import com.rokid.hud.shared.protocol.FuelStationItem

/**
 * 안경 지도에 그릴 주유소 가격 라벨 문구 (v2.22).
 *
 * 안경은 단색(녹색)만 표시하므로 색으로 최저가를 구분할 수 없다. 대신
 *  - 최저가는 앞에 `★` 를 붙이고 **밝은 상자**로 반전해 그린다,
 *  - 나머지는 가격 숫자만 작게 쓴다.
 * (컬러를 지원하는 기기에서는 HudView 가 최저가 상자를 주황색으로 그린다.)
 */
object FuelPriceLabels {

    /** 1,589원 → "1,589" */
    fun priceText(priceWon: Int): String =
        if (priceWon <= 0) "" else String.format(java.util.Locale.KOREA, "%,d", priceWon)

    /** 지도 라벨 한 줄. 예: "★1,589" / "1,640" / "LPG" (가격 없으면 유종만) */
    fun label(item: FuelStationItem): String {
        val price = priceText(item.priceWon)
        val kind = kindShort(item.kind)
        return when {
            price.isBlank() -> kind
            item.isCheapest -> "★$price"
            else -> price
        }
    }

    /** 유종 짧은 이름 — 지도 라벨·목록에 쓴다. */
    fun kindShort(kind: String): String = when (kind.lowercase()) {
        "diesel" -> "경유"
        "lpg" -> "LPG"
        "ev" -> "EV"
        else -> "휘발유"
    }

    /** 가격이 있는 항목만(지도에 숫자를 쓸 수 있는 것). */
    fun priced(items: List<FuelStationItem>): List<FuelStationItem> =
        items.filter { it.priceWon > 0 && (it.lat != 0.0 || it.lng != 0.0) }

    /** 가격이 가장 싼 항목. 없으면 null. */
    fun cheapest(items: List<FuelStationItem>): FuelStationItem? =
        items.filter { it.priceWon > 0 }.minByOrNull { it.priceWon }
}
