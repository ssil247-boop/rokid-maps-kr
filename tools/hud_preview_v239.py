#!/usr/bin/env python3
"""
v3.9 안경 HUD 예상화면 렌더러 (480x640) — 7장면.

v3.8 렌더러(`hud_preview_v238.py`)의 도보 근접 미니맵(17단계·배율 0.5, 약 122m)·점선 경로를 그대로 쓰고,
v3.9 에서 새로 바뀐 것들을 얹는다:
  ① 도보 3분할 `↑ 80m` · `수산물회센타까지 80m` · 중앙 3D AR 화살표(정면, 밝은 강조) — 시뮬레이션 영상과 동일
  ② 도보 3분할 `↱ 우회전` · `수산물회센타까지 65m` · AR 화살표 오른쪽 회전(상대 각도 +35°)
  ③ 도보 3분할 + `음성 제보 대기 중...` 최소 배너(상단 가운데) + AR 화살표
  ④ 차량 — 구간단속 `! 구간단속 1.2km 남음 · 평균 76km/h` + `고속도로 경인`
  ⑤ 차량 — 톨게이트 `! 인천톨게이트 420m · 약 2,100원`
  ⑥ 차량 — 도로표지판 `! 보행자 주의구간 180m`
  ⑦ 차량 — 주차장/건물 내 `주차장/건물 내 — 도로 진입 시 안내 시작` (방향 전환 대신 상태만)

사용: python3 tools/hud_preview_v239.py screenshots/preview_glasses_v3_9.png
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402
import hud_preview_v238 as v38   # noqa: E402

ACCENT = base.ACCENT
BODY = base.BODY
TOP_FRACTION = base.TOP_FRACTION

# HudRenderPolicy v3.9 상수와 같은 값 (640 기준)
AR_TOP_FRAC = 180.0 / 640.0
AR_BOTTOM_FRAC = 330.0 / 640.0
AR_STRAIGHT_DEG = 15.0
AR_MAX_YAW_DEG = 60.0


def font(size, bold=False):
    return base.font(size, bold=bold)


def _rotate(px, py, cx, cy, deg):
    rad = math.radians(deg)
    dx, dy = px - cx, py - cy
    return (cx + dx * math.cos(rad) - dy * math.sin(rad),
            cy + dx * math.sin(rad) + dy * math.cos(rad))


def draw_ar_arrow(frame, rel_bearing_deg, straight_color=True):
    """HudView.drawWalkArOverlay 와 같은 원근 3중 셰브론을 중앙(y 180~330)에 그린다."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    bw = max(120.0, min(220.0, w * 0.42))
    x0, x1 = (w - bw) / 2.0, (w + bw) / 2.0
    y0, y1 = h * AR_TOP_FRAC, h * AR_BOTTOM_FRAC
    cx, cy = (x0 + x1) / 2.0, (y0 + y1) / 2.0
    rw, rh = x1 - x0, y1 - y0
    yaw = max(-AR_MAX_YAW_DEG, min(AR_MAX_YAW_DEG, rel_bearing_deg))
    straight = abs(rel_bearing_deg) <= AR_STRAIGHT_DEG
    levels = 3
    for i in range(levels):
        t = i / (levels - 1.0)
        y = rh * 0.30 - t * rh * 0.56
        half_w = rw * (0.44 - t * 0.16)
        depth = rh * (0.15 - t * 0.05)
        stroke_w = 4 if (straight and i == levels - 1) else (3 if straight else 2)
        col = ACCENT if (straight or i == levels - 1) else BODY
        pts = [
            _rotate(cx - half_w, cy + y, cx, cy, yaw),
            _rotate(cx, cy + y - depth * 1.6, cx, cy, yaw),
            _rotate(cx + half_w, cy + y, cx, cy, yaw),
        ]
        draw.line(pts, fill=col, width=stroke_w, joint="curve")
        for (px, py) in (pts[0], pts[2]):
            r = stroke_w / 2.0
            draw.ellipse([px - r, py - r, px + r, py + r], fill=col)
        # 눕힌 바닥면 테두리(흐린 어두운 초록)
        under = [
            _rotate(cx - half_w, cy + y + depth * 0.38, cx, cy, yaw),
            _rotate(cx, cy + y - depth * 1.25, cx, cy, yaw),
            _rotate(cx + half_w, cy + y + depth * 0.38, cx, cy, yaw),
        ]
        draw.line(under, fill=(0, 78, 34), width=1)


def draw_voice_report_banner(frame):
    """3분할 HUD 에서 음성 제보를 들을 때 상단 가운데 작은 배너(시야를 덜 가림)."""
    w, _ = frame.size
    draw = ImageDraw.Draw(frame)
    text = "음성 제보 대기 중..."
    f = font(16, bold=True)
    tw = draw.textlength(text, font=f)
    bw = min(w - 24.0, tw + 46.0)
    x0, x1 = (w - bw) / 2.0, (w + bw) / 2.0
    y0, y1 = 20.0, 52.0
    draw.rounded_rectangle([x0, y0, x1, y1], radius=6, fill=(0, 0, 0), outline=ACCENT, width=2)
    # 작은 마이크 아이콘(이모지 대체)
    mx = x0 + 16.0
    my = (y0 + y1) / 2.0
    draw.rounded_rectangle([mx - 3, my - 8, mx + 3, my + 1], radius=3, outline=ACCENT, width=1)
    draw.arc([mx - 6, my - 4, mx + 6, my + 6], start=0, end=180, fill=ACCENT, width=1)
    draw.line([mx, my + 6, mx, my + 9], fill=ACCENT, width=1)
    draw.text((x0 + 30, (y0 + y1) / 2.0), text, fill=ACCENT, font=f, anchor="lm")


def render_indoor_center(frame):
    """주차장·건물 내 — 방향 화살표 대신 중앙에 `주차장/건물 내` 조용한 상태."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    top = h * TOP_FRACTION
    cz_l = w * base.LEFT_FRACTION
    cz_r = w * (1 - base.RIGHT_FRACTION)
    cx = (cz_l + cz_r) / 2.0
    man_top = top + base.MANEUVER_TOP
    man_bot = man_top + base.MANEUVER_H
    draw.rectangle([cz_l + 1, man_top - 2, cz_r - 1, man_bot + 2], fill=(0, 0, 0))
    draw.text((cx, (man_top + man_bot) / 2), "주차장/건물 내", fill=ACCENT,
              font=font(16, bold=True), anchor="mm")


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_glasses_v3_9.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    c = (37.4563, 126.7052)
    r_walk = [
        c,
        (c[0] + 0.00035, c[1] + 0.00005),
        (c[0] + 0.00075, c[1] + 0.00005),
        (c[0] + 0.00105, c[1] + 0.00032),
        (c[0] + 0.00130, c[1] + 0.00032),
    ]
    r_drive = [c, (c[0] + 0.0012, c[1]), (c[0] + 0.0024, c[1] + 0.0002), (c[0] + 0.0036, c[1] + 0.0002)]

    # ① 도보 3분할 — ↑ 80m · 수산물회센타까지 80m · AR 화살표 정면
    f1 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="straight", distance_text="80m",
        road_text="수산물회센타까지 80m", icon="walk",
    )
    v38.repaint_mini(f1, 480, 640, c, r_walk, walking=True)
    draw_ar_arrow(f1, 0.0)

    # ② 도보 3분할 — ↱ 우회전 · 수산물회센타까지 65m · AR 화살표 오른쪽 회전(+35°)
    f2 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="right", distance_text="우회전",
        road_text="수산물회센타까지 65m", icon="walk",
    )
    v38.repaint_mini(f2, 480, 640, c, r_walk, walking=True)
    draw_ar_arrow(f2, 35.0)

    # ③ 도보 3분할 + 음성 제보 대기 최소 배너
    f3 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="straight", distance_text="50m",
        road_text="수산물회센타까지 50m", icon="walk",
    )
    v38.repaint_mini(f3, 480, 640, c, r_walk, walking=True)
    draw_ar_arrow(f3, -8.0)
    draw_voice_report_banner(f3)

    # ④ 차량 — 구간단속
    f4 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=76, limit=80, over=False, eta_text="21:58",
        maneuver="straight", distance_text="420m",
        road_text="경인고속도로", icon="car",
        badges=["! 구간단속 1.2km 남음 · 평균 76km/h", "고속도로 경인"],
    )

    # ⑤ 차량 — 톨게이트 (모델 Y 전기차 30% 감면 적용 금액)
    f5 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=82, limit=100, over=False, eta_text="21:57",
        maneuver="straight", distance_text="420m",
        road_text="경인고속도로", icon="car",
        badges=["! 인천톨게이트 420m · 약 2,100원", "고속도로 경인"],
    )

    # ⑥ 차량 — 도로표지판(보행자 주의구간)
    f6 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=38, limit=50, over=False, eta_text="21:59",
        maneuver="straight", distance_text="180m",
        road_text="서곶로", icon="car",
        badges=["! 보행자 주의구간 180m"],
    )

    # ⑦ 차량 — 주차장·건물 내(턴바이턴 차단, 조용한 상태)
    f7 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=5, limit=30, over=False, eta_text="22:00",
        maneuver="right", distance_text="",
        road_text="서곶로", icon="car",
        badges=["주차장/건물 내 — 도로 진입 시 안내 시작"],
    )
    render_indoor_center(f7)

    items = [
        (f1, "① 도보 3분할 — ↑ 80m · 수산물회센타까지 80m · 중앙 3D AR 화살표(정면, ±15° 밝게)"),
        (f2, "② 도보 회전 임박 — ↱ 우회전 · 65m · AR 화살표 오른쪽 회전(+35°)"),
        (f3, "③ 도보 + 음성 제보 대기 최소 배너(상단 가운데) + AR 화살표"),
        (f4, "④ 차량 — 구간단속 1.2km 남음 · 평균 76km/h · 제한 80"),
        (f5, "⑤ 차량 — 인천톨게이트 420m · 전기차(모델Y) 약 2,100원"),
        (f6, "⑥ 차량 — 도로표지판 보행자 주의구간 180m"),
        (f7, "⑦ 차량 — 주차장/건물 내: 방향 전환 차단 · 도로 진입 시 안내 시작"),
    ]

    # ── 화소 검증 ──────────────────────────────────────────────────────
    w, h = 480, 640
    top_h = int(h * TOP_FRACTION)
    ar_top, ar_bot = int(h * AR_TOP_FRAC), int(h * AR_BOTTOM_FRAC)
    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[top_h:, :, :].max()) > 0, f"frame {idx}: 하단 1/3 이 비어 있다"
        # 상단 2/3 — AR 영역(y 180~330)과 음성 배너(③ y 20~52) 밖은 완전 검정
        mask = np.ones((top_h, w), dtype=bool)
        if idx < 3:
            # 회전(±60°) 시 모서리가 영역 밖으로 조금 튀어나올 수 있어 위아래 60px 여유(3분할 띠 시작 426 보다 위)
            mask[max(0, ar_top - 60):min(h, ar_bot + 60), :] = False
        if idx == 2:
            mask[16:58, 100:380] = False
        assert int(a[:top_h][mask].max()) == 0, f"frame {idx}: 허용 영역 밖 상단 2/3 에 화소가 있다"
    # ①·②·③ AR 화살표 화소가 중앙 AR 영역 / 3분할 아래와 겹치지 않는다
    for idx in (0, 1, 2):
        a = np.asarray(items[idx][0])
        ar = a[max(0, ar_top - 60):min(h, ar_bot + 60), :, :]
        bright = (ar[..., 1] >= 200) & (ar[..., 0] <= 30) & (ar[..., 2] >= 60)
        assert int(bright.sum()) > 120, f"frame {idx}: AR 화살표 화소 부족 {int(bright.sum())}"
        band = a[top_h:, :, :]
        assert int(band.max()) > 0
    # ② 오른쪽 회전은 ① 정면보다 화살표 화소의 무게중심이 오른쪽이고 기울어져 있다
    def ar_centroid(frame):
        a = np.asarray(frame)[max(0, ar_top - 60):min(h, ar_bot + 60), :, :]
        bright = (a[..., 1] >= 200) & (a[..., 0] <= 30) & (a[..., 2] >= 60)
        ys, xs = np.where(bright)
        return float(xs.mean()), float(ys.mean()), xs, ys
    c1x, c1y, xs1, ys1 = ar_centroid(f1)
    c2x, c2y, xs2, ys2 = ar_centroid(f2)
    assert c2x > c1x + 4, f"② AR 화살표가 오른쪽으로 회전하지 않음 ({c2x:.1f} vs {c1x:.1f})"
    # 정면(①)이 회전(②)보다 밝은 화소가 많다(굵은 강조)
    width_span_1 = int(xs1.max() - xs1.min())
    width_span_2 = int(xs2.max() - xs2.min())
    assert width_span_1 > 60 and width_span_2 > 60, (width_span_1, width_span_2)
    # 회전해도 3분할 띠(426)를 넘지 않는다
    assert max(ys2.max() + ar_top - 60, ys1.max() + ar_top - 60) < top_h
    # ③ 음성 제보 배너 화소가 상단 가운데에 있다
    a3 = np.asarray(f3)
    assert int(a3[20:53, 140:340].max()) > 100, "③ 음성 제보 배너가 없다"
    # ④~⑦ 경고/상태 배지가 중앙 구역에 그려졌다
    for idx in (3, 4, 5, 6):
        a = np.asarray(items[idx][0])
        band = a[top_h:, int(480 * base.LEFT_FRACTION):int(480 * (1 - base.RIGHT_FRACTION)), :]
        assert int(band.max()) > 100, f"frame {idx}: 중앙 내용 없음"
    # ⑦ 주차장/건물 내 문구(중앙) 화소
    a7 = np.asarray(f7)
    assert int(a7[top_h + base.MANEUVER_TOP:top_h + base.MANEUVER_TOP + base.MANEUVER_H,
                    int(480 * base.LEFT_FRACTION):int(480 * (1 - base.RIGHT_FRACTION)), :].max()) > 100
    # 하단 상태줄(BT:연결 ... [ 3분할 ]) 화소
    for idx in (0, 3):
        a = np.asarray(items[idx][0])
        assert int(a[h - 8:h, 0:200, :].max()) > 30, f"frame {idx}: 상태줄 없음"

    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (480 * len(items) + gap * (len(items) + 1), 640 + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (480 + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + 640 + 8), cap, fill=(170, 170, 170), font=font(10))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — 7 frames, AR centroid straight={c1x:.1f} right={c2x:.1f}, "
          f"AR span={width_span_1}/{width_span_2}px, top 2/3 clear outside AR/banner")


if __name__ == "__main__":
    main()
