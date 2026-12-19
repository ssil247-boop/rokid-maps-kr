#!/usr/bin/env python3
"""
v5.0 안경 HUD 예상화면 (480x640) — **신호등 배지 · 터널 아치 포털 · 다이내믹 줌 · 급커브/사고다발 배지**.

  ① v5.0 신호등 진행 — 가운데 아래 `[▲ 진행 12s]` 상자 · 오른쪽 미니맵 기본 배율(16단계·0.7)
  ② v5.0 신호등 정지 + 다이내믹 줌 — `[■ 정지 25s]` · 교차로 300m 안이라 오른쪽 미니맵이 1.45배 확대
     (중앙 AR 은 ①·② 픽셀 동일 — v4.4 스무스 AR 그대로)
  ③ v5.0 터널 아치 포털 — 차선 화살표 자리에 `∩` 아치 외곽 + 내부 원근 선 + 진행 화살표(▲),
     도로명 `원이시루 터널 진입` · `[● 황색]`
  ④ v5.0 급커브·사고다발 주의 배지 — `급커브 주의구간 300m` + `[■ 정지 25s]` · 미니맵 확대 유지

모든 새 요소는 단색 녹색 #00FF66 (알파·굵기·패턴으로만 위계). 중앙 AR(상단 2/3)은 건드리지 않는다.

사용: python3 tools/hud_preview_v250.py screenshots/preview_glasses_v5_0.png
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402
import hud_preview_v243 as v43    # noqa: E402
import hud_preview_v244 as v44    # noqa: E402
import hud_preview_v246 as v46    # noqa: E402

W, H = 480, 640
GREEN = (0, 255, 102)
TOP_H = int(H * base.TOP_FRACTION)  # 426
RIGHT_X0 = int(round(W * (1.0 - base.RIGHT_FRACTION)))  # 345

CENTER_X0 = int(round(W * base.LEFT_FRACTION))   # 134
CENTER_X1 = RIGHT_X0                             # 345
BAND_BOTTOM = H - base.STATUS_LINE_H             # 624
SIGNAL_TOP = TOP_H + 179                         # 605.67
SIGNAL_H = 18
BADGE_TOP = TOP_H + 136
BADGE_H = 18
PORTAL_TOP = TOP_H + 2
PORTAL_BOTTOM = TOP_H + 48
DZ_GAIN = 0.45


def draw_signal_badge(frame, text):
    """HudView.drawTripleSignalBadge — 가운데 아래 상자 + 밝은 글자."""
    d = ImageDraw.Draw(frame)
    f = v43.font(13, bold=True)
    tw = d.textlength(text, font=f)
    cx = (CENTER_X0 + CENTER_X1) / 2.0
    cy = SIGNAL_TOP + SIGNAL_H / 2.0
    box_w = tw + 10
    box_h = SIGNAL_H - 2
    d.rounded_rectangle([cx - box_w / 2, cy - box_h / 2, cx + box_w / 2, cy + box_h / 2],
                        radius=3, fill=GREEN)
    d.text((cx, cy), text, fill=(0, 0, 0), font=f, anchor="mm")


def draw_caution_badge(frame, text):
    """가운데 배지 줄 — 어두운 상자 + 밝은 글자 (HudView 배지 줄과 같은 자리)."""
    d = ImageDraw.Draw(frame)
    f = v43.font(12, bold=True)
    x0 = CENTER_X0 + 4
    y0 = BADGE_TOP
    tw = d.textlength(text, font=f)
    d.rounded_rectangle([x0, y0, x0 + tw + 10, y0 + BADGE_H], radius=3, fill=(0, 60, 30))
    d.text((x0 + 5, y0 + BADGE_H / 2), text, fill=GREEN, font=f, anchor="lm")


def draw_tunnel_portal(frame):
    """HudView.drawTripleTunnelPortal — `∩` 아치 외곽 + 내부 원근 선 + 진행 화살표(▲)."""
    d = ImageDraw.Draw(frame, "RGBA")
    cx = (CENTER_X0 + CENTER_X1) / 2.0
    top = PORTAL_TOP + 2
    bottom = PORTAL_BOTTOM - 1
    half_h = (bottom - top) / 2.0
    outer_r = min(half_h, (CENTER_X1 - CENTER_X0) * 0.22)
    inner_r = outer_r * 0.62
    arch_top = top
    base_y = bottom
    # 외곽 아치: 두 기둥 + 반원
    d.arc([cx - outer_r, arch_top, cx + outer_r, arch_top + 2 * outer_r], 180, 360, fill=GREEN, width=3)
    d.line([(cx - outer_r, arch_top + outer_r), (cx - outer_r, base_y)], fill=GREEN, width=3)
    d.line([(cx + outer_r, arch_top + outer_r), (cx + outer_r, base_y)], fill=GREEN, width=3)
    # 내부 아치
    itop = arch_top + (outer_r - inner_r)
    d.arc([cx - inner_r, itop, cx + inner_r, itop + 2 * inner_r], 180, 360, fill=GREEN + (150,), width=2)
    d.line([(cx - inner_r, itop + inner_r), (cx - inner_r, base_y)], fill=GREEN + (150,), width=2)
    d.line([(cx + inner_r, itop + inner_r), (cx + inner_r, base_y)], fill=GREEN + (150,), width=2)
    # 내부 원근 선
    d.line([(cx - inner_r * 0.42, base_y), (cx - inner_r * 0.30, itop + inner_r * 0.55)], fill=GREEN + (150,), width=2)
    d.line([(cx + inner_r * 0.42, base_y), (cx + inner_r * 0.30, itop + inner_r * 0.55)], fill=GREEN + (150,), width=2)
    # 진행 화살표(▲)
    ay = base_y - (base_y - (arch_top + outer_r)) * 0.40
    s = inner_r * 0.62
    d.polygon([(cx, ay - s * 0.70), (cx - s * 0.56, ay + s * 0.42), (cx, ay + s * 0.10),
               (cx + s * 0.56, ay + s * 0.42)], fill=GREEN)


def zoom_minimap(frame, gain=DZ_GAIN):
    """다이내믹 줌 — 오른쪽 미니맵 사각형을 가운데 기준 1/(1+gain) 만큼 잘라 키운다."""
    mx0 = RIGHT_X0 + 2
    my0 = TOP_H + 4
    mx1 = W - 4
    my1 = H - base.STATUS_LINE_H - 4
    mw, mh = mx1 - mx0, my1 - my0
    crop_w, crop_h = int(mw / (1.0 + gain)), int(mh / (1.0 + gain))
    cx, cy = (mx0 + mx1) // 2, (my0 + my1) // 2
    box = (cx - crop_w // 2, cy - crop_h // 2, cx - crop_w // 2 + crop_w, cy - crop_h // 2 + crop_h)
    crop = frame.crop(box).resize((mw, mh), Image.LANCZOS)
    frame.paste(crop, (mx0, my0))
    return frame


def center_ar(frame, geom):
    v44.draw_straight_v44(frame, 0.10, geom)
    return frame


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_glasses_v5_0.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    c = (37.4563, 126.7052)
    route = [c, (c[0] + 0.0019, c[1]), (c[0] + 0.0019, c[1] + 0.0016)]
    turn_point = route[1]
    CAMERA_M = 300

    hz, bottom_frac = 0.42, 0.2925
    geom = v44.v44_geom(W, H, hz, bottom_frac, 0.0, 0.0)

    # ① 신호등 진행 (기본 배율)
    f1 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=48, limit=50, over=False, eta_text="21:58",
        maneuver="right", distance_text="280m", road_text="만수로", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    center_ar(f1, geom)
    v46.draw_after_minimap(f1, c, route, turn_point, camera_dist=CAMERA_M, cam_limit=50)
    draw_signal_badge(f1, "[▲ 진행 12s]")

    # 02 신호등 정지 + 다이내믹 줌 (미니맵 1.45배)
    f2 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=42, limit=50, over=False, eta_text="21:58",
        maneuver="right", distance_text="280m", road_text="만수로", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    center_ar(f2, geom)
    v46.draw_after_minimap(f2, c, route, turn_point, camera_dist=CAMERA_M, cam_limit=50)
    zoom_minimap(f2)
    draw_signal_badge(f2, "[■ 정지 25s]")

    # ③ 터널 아치 포털 + [● 황색]
    f3 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=44, limit=50, over=False, eta_text="21:58",
        maneuver="straight", distance_text="180m", road_text="원이시루 터널 진입", icon="car",
        lanes=(),
    )
    center_ar(f3, geom)
    v46.draw_after_minimap(f3, c, route, turn_point, camera_dist=160, cam_limit=50, underpass=True)
    draw_tunnel_portal(f3)
    draw_signal_badge(f3, "[● 황색]")

    # ④ 급커브·사고다발 주의 배지 + 확대 미니맵
    f4 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=52, limit=50, over=False, eta_text="21:58",
        maneuver="right", distance_text="160m", road_text="만수로", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    center_ar(f4, geom)
    v46.draw_after_minimap(f4, c, route, turn_point, camera_dist=CAMERA_M, cam_limit=50)
    zoom_minimap(f4)
    draw_caution_badge(f4, "급커브 주의구간 300m")
    draw_signal_badge(f4, "[■ 정지 25s]")

    # ── 화소 검증 ────────────────────────────────────────────────
    a1, a2, a3, a4 = [np.asarray(f).astype(int) for f in (f1, f2, f3, f4)]

    # 중앙 AR(상단 2/3, 오른쪽 미니맵 제외)은 ①·② 픽셀 동일 — AR 유지
    assert np.array_equal(a1[:TOP_H, :RIGHT_X0], a2[:TOP_H, :RIGHT_X0]), "중앙 AR 이 바뀌었다"
    ys, _ = np.where((a2[:TOP_H, :, 1] >= 70) & (a2[:TOP_H, :, 0] <= 20))
    assert len(ys) > 150 and int(ys.max()) < TOP_H, "중앙 AR 화소 이상"
    # 상단 2/3 오른쪽(미니맵 밖)은 검정
    assert int(np.asarray(f2)[:TOP_H, RIGHT_X0:, :].max()) == 0

    def bright(a, box):
        sub = a[box[1]:box[3], box[0]:box[2], :]
        return int(((sub[..., 1] >= 200) & (sub[..., 0] <= 60)).sum())

    # ① 신호 배지 상자(가운데 아래) — 밝은 글자/상자 화소
    sig_box = (CENTER_X0 + 4, SIGNAL_TOP, CENTER_X1 - 4, SIGNAL_TOP + SIGNAL_H)
    b1 = bright(a1, sig_box)
    assert b1 > 250, f"① 신호 배지 화소 부족 {b1}"

    # ② 다이내믹 줌 — 미니맵 밝은 초록 화소가 ①보다 늘어난다(같은 도로·경로를 더 크게)
    map_rect = (RIGHT_X0 + 2, TOP_H + 4, W - 4, H - base.STATUS_LINE_H - 4)

    def green_px(a):
        # 지도 중심 위쪽 가로 띠에서 밝은 초록(경로선·화살표) 두께를 잰다 — 확대하면 1.45배 두꺼워진다
        row = int((map_rect[1] + map_rect[3]) / 2 - 40)
        sub = a[row - 3:row + 4, map_rect[0]:map_rect[2], :]
        return int(((sub[..., 1] >= 120) & (sub[..., 1] >= sub[..., 0] + 40)).sum())

    g1, g2 = green_px(a1), green_px(a2)
    assert g2 > int(g1 * 1.3), f"② 다이내믹 줌 확대 화소 {g1} → {g2} 가 부족"
    # 미니맵 픽셀 자체가 ①과 달라졌는지(확대됨)
    m1 = a1[map_rect[1]:map_rect[3], map_rect[0]:map_rect[2], :]
    m2 = a2[map_rect[1]:map_rect[3], map_rect[0]:map_rect[2], :]
    zoom_diff = int((np.abs(m1 - m2).sum(axis=-1) > 30).sum())
    assert zoom_diff > 3000, f"② 미니맵 확대 차이 화소 부족 {zoom_diff}"

    # ③ 터널 포털 — 아치 자리(차선 줄)에 밝은 녹색 화소, ① 차선 줄에는 없던 모양
    portal_box = (CENTER_X0 + 4, PORTAL_TOP, CENTER_X1 - 4, PORTAL_BOTTOM + 2)
    p3 = bright(a3, portal_box)
    assert p3 > 250, f"③ 터널 아치 포털 화소 부족 {p3}"
    # 아치 안쪽(중앙)은 위·양옆보다 어두운 배경/그래픽이 있고, ③·① 포털 영역이 크게 다르다
    diff = int((np.abs(a3[PORTAL_TOP:PORTAL_BOTTOM + 2, CENTER_X0:CENTER_X1, :] -
                       a1[PORTAL_TOP:PORTAL_BOTTOM + 2, CENTER_X0:CENTER_X1, :]).sum(axis=-1) > 30).sum())
    assert diff > 400, f"③ 포털 영역이 ① 과 충분히 달라야 한다 {diff}"
    # ③ 도로명 줄 `원이시루 터널 진입` 글자
    road_box = (CENTER_X0 + 4, TOP_H + 108, CENTER_X1 - 4, TOP_H + 132)
    assert bright(a3, road_box) > 200, "③ 터널 도로명 글자 부족"

    # ④ 주의 배지 — 배지 줄에 화소
    badge_box = (CENTER_X0 + 4, BADGE_TOP, CENTER_X1 - 4, BADGE_TOP + BADGE_H)
    b4 = bright(a4, badge_box)
    assert b4 > 150, f"④ 주의 배지 화소 부족 {b4}"

    items = [
        (f1, "① v5.0 신호등 진행 — `[▲ 진행 12s]` · 오른쪽 미니맵 기본 배율 (중앙 AR 동일)"),
        (f2, "② v5.0 정지 + 다이내믹 줌 — `[■ 정지 25s]` · 교차로 300m 안 → 미니맵 1.45배 확대"),
        (f3, "③ v5.0 터널 아치 포털 — ∩ 아치+원근선+▲ · `원이시루 터널 진입` · `[● 황색]`"),
        (f4, "④ v5.0 주의 배지 — `급커브 주의구간 300m` + `[■ 정지 25s]` · 확대 미니맵 유지"),
    ]
    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (W * len(items) + gap * (len(items) + 1), H + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (W + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + H + 8), cap, fill=(170, 170, 170), font=v43.font(10))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — signal px {b1}, minimap band px {g1}→{g2} (x{g2/max(1,g1):.2f}) zoom diff {zoom_diff}, "
          f"portal px {p3} (diff {diff}), road label px {bright(a3, road_box)}, caution badge px {b4}, center AR identical")


if __name__ == "__main__":
    main()
