#!/usr/bin/env python3
"""
v3.7 안경 HUD 예상화면 렌더러 (480x640) — 대중교통 자동 승차 인식 · 시작 단계 판단 ·
현재 정류장/하차역 안내 문구.

v3.6 렌더러(`hud_preview_v236.py`)의 하단 3분할 AR HUD 렌더 함수를 그대로 써서,
v3.7 에서 대중교통 승차 중 HUD 가 어떻게 보이는지 네 장면으로 보여 준다.
  ① 버스 정류장 도착·대기 — 버스 아이콘 · `72번 · 3분 후 도착` · 현재 시청앞 정류장, 하차할 구월사거리까지 3정류장 남음
  ② 자동 승차 확인 — 속도 상승 + `72번 · 잠시 후 도착` · `72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.`
  ③ 버스 승차 중(통과) — `현재 남동구청 정류장, 하차할 구월사거리 정류장까지 2정류장 남음`
  ④ 지하철 1호선 승차 중(1정류장 남음) — `현재 동암역, 1정류장 남았습니다. 다음 인천역에서 내리세요`

사용: python3 tools/hud_preview_v237.py screenshots/preview_glasses_v3_7.png
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402

FONT = base.FONT_B2


def font(size, bold=False):
    return base.font(size, bold=bold)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_glasses_v3_7.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    c1 = (37.4563, 126.7052)
    r1 = [c1, (c1[0] + 0.0018, c1[1]), (c1[0] + 0.0040, c1[1])]

    # ① 버스 정류장 도착·대기 — 버스 아이콘, 실시간 도착, 현재 정류장·하차할 정류장까지 남은 수
    f1 = base.render_triple(
        480, 640, c1, r1, turn_point=(c1[0] + 0.0040, c1[1]),
        speed=0, limit=-1, over=False, eta_text="20:56",
        maneuver="straight", distance_text="",
        road_text="시청앞 승차 — 72번 버스", icon="bus",
        arrival_text="72번 · 3분 후 도착",
    )

    # ② 자동 승차 확인 — 실시간 도착 임박(잠시 후) + 속도 상승, 확인 음성
    f2 = base.render_triple(
        480, 640, c1, r1, turn_point=(c1[0] + 0.0040, c1[1]),
        speed=19, limit=-1, over=False, eta_text="20:56",
        maneuver="straight", distance_text="",
        road_text="탑승 확인 — 72번 버스", icon="bus",
        arrival_text="72번 · 잠시 후 도착",
    )

    # ③ 버스 승차 중 — 현재 남동구청 정류장, 하차할 구월사거리 정류장까지 2정류장 남음
    f3 = base.render_triple(
        480, 640, c1, r1, turn_point=(c1[0] + 0.0040, c1[1]),
        speed=28, limit=-1, over=False, eta_text="20:58",
        maneuver="straight", distance_text="",
        road_text="현재 남동구청 · 2정류장 남음", icon="bus",
        arrival_text="",
    )

    # ④ 지하철 1호선 승차 중 — 현재 동암역, 1정류장 남았습니다. 다음 인천역에서 내리세요
    f4 = base.render_triple(
        480, 640, c1, r1, turn_point=(c1[0] + 0.0040, c1[1]),
        speed=24, limit=-1, over=False, eta_text="21:04",
        maneuver="straight", distance_text="",
        road_text="현재 동암역 · 1정류장 남음", icon="subway",
        arrival_text="",
    )

    items = [(f1, "① 버스 정류장 대기 — 72번 · 3분 후 도착"),
             (f2, "② 자동 승차 확인 — 72번 · 잠시 후 도착 · 속도 상승"),
             (f3, "③ 버스 승차 중 — 현재 남동구청 정류장, 하차할 구월사거리 정류장까지 2정류장 남았습니다."),
             (f4, "④ 지하철 승차 중 — 현재 동암역, 1정류장 남았습니다. 다음 인천역에서 내리세요.")]

    top_h = int(640 * base.TOP_FRACTION)
    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[:top_h, :, :].max()) == 0, f"frame {idx}: 상단 2/3 에 화소가 있다"
        assert int(a[top_h:, :, :].max()) > 0, f"frame {idx}: 하단 1/3 이 비어 있다"

    gap, cap_h = 16, 38
    sheet = Image.new("RGB", (480 * len(items) + gap * (len(items) + 1), 640 + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (480 + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + 640 + 8), cap, fill=(170, 170, 170), font=font(12))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")


if __name__ == "__main__":
    main()
