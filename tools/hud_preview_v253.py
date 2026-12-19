#!/usr/bin/env python3
"""
v5.3 안경 HUD 예상화면 (480x640, 단색 녹색 #00FF66) — **대중교통 승차 배너·정거장 남음 · 고속도로·IC/JC 진입 안내**.

  ① 대중교통 — 아래 한 줄 `시청앞 정류장 · 72번 버스 탑승`(승차 배너) · 도로명 줄 `현재 남동구청 정류장 · 3정거장 남음`
  ② 고속도로 진입 — 도로명 줄 `서인천IC · 경인고속도로 진입 · 서울 방면` · 배지 `고속도로 진입` · `400m`
  ③ 고속도로 출구·요금소 — 도로명 줄 `신월IC · 고속도로 출구 · 서울 방면` · 배지 `고속도로 출구`

사용: python3 tools/hud_preview_v253.py [출력파일]
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402
import hud_preview_v243 as v43    # noqa: E402

W, H = 480, 640
GREEN = (0, 255, 102)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_3/preview_glasses_v5_3.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    c = (37.4563, 126.7052)
    route = [c, (c[0] + 0.0019, c[1]), (c[0] + 0.0019, c[1] + 0.0016)]

    # ① 대중교통 승차 배너 + 정거장 남음 — HudRenderPolicy.TRIPLE_TRANSIT_STOP_TEXT_SIZE(15) · 배너 글자 크기(11.5) 반영
    road0, banner0 = base.ROAD_TEXT_SIZE, base.TRANSIT_ARRIVAL_TEXT_SIZE
    base.ROAD_TEXT_SIZE = 15
    base.TRANSIT_ARRIVAL_TEXT_SIZE = 11.5
    f1 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=24, limit=50, over=False, eta_text="21:58",
        maneuver="straight", distance_text="120m",
        road_text="남동구청 · 3정거장 남음", icon="bus",
        arrival_text="시청앞 정류장 · 72번 버스 탑승",
    )
    base.ROAD_TEXT_SIZE = road0
    base.TRANSIT_ARRIVAL_TEXT_SIZE = banner0

    # ② 고속도로 진입 — 사전 안내 `400m` + 배지 (`경인고속도로 진입` = hudText)
    f2 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=88, limit=100, over=False, eta_text="21:58",
        maneuver="straight", distance_text="400m",
        road_text="경인고속도로 진입", icon="car",
        badges=("고속도로 진입",),
    )

    # ③ 고속도로 출구 — `신월IC 출구` = hudText
    f3 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=72, limit=100, over=False, eta_text="21:58",
        maneuver="right", distance_text="300m",
        road_text="신월IC 출구", icon="car",
        badges=("고속도로 출구",),
    )

    a1, a2, a3 = [np.asarray(f).astype(int) for f in (f1, f2, f3)]

    def bright(a, box):
        sub = a[box[1]:box[3], box[0]:box[2], :]
        return int(((sub[..., 1] >= 200) & (sub[..., 0] <= 60)).sum())

    center_x0, center_x1 = int(W * 0.28), int(W * 0.72)
    top = int(H * 2 / 3)
    # ① 승차 배너 줄(가운데 맨 아래, y ≈ top + 179~197)
    banner_box = (center_x0, top + 176, center_x1, top + 200)
    hud1 = bright(a1, banner_box)
    assert hud1 > 150, f"① 승차 배너 글자 화소 부족 {hud1}"
    # ① 도로명 줄(정거장 남음)
    road_box = (center_x0, top + 120, center_x1, top + 146)
    assert bright(a1, road_box) > 120, "① 정거장 남음 줄 화소 부족"
    # ② 고속도로 진입 도로명 줄 + 배지
    assert bright(a2, road_box) > 120, "② 고속도로 진입 줄 화소 부족"
    badge_box = (center_x0, top + 58, center_x1, top + 80)
    assert bright(a2, badge_box) > 100, "② 고속도로 진입 배지 화소 부족"
    assert bright(a3, badge_box) > 100, "③ 고속도로 출구 배지 화소 부족"

    items = [
        (f1, "① 대중교통 — `시청앞 정류장 · 72번 버스 탑승`(승차 배너) · `남동구청 · 3정거장 남음`"),
        (f2, "② 고속도로 진입 — `경인고속도로 진입` · 배지 `고속도로 진입` · 400m (폰 배너: 서인천IC · 경인고속도로 진입 · 서울 방면)"),
        (f3, "③ 고속도로 출구 — `신월IC 출구` · 배지 `고속도로 출구` · 300m"),
    ]
    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (W * len(items) + gap * (len(items) + 1), H + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (W + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + H + 8), cap, fill=(170, 170, 170), font=v43.font(8.5))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — ① banner {hud1}, ② badge {bright(a2, badge_box)}, ③ badge {bright(a3, badge_box)}")


if __name__ == "__main__":
    main()
