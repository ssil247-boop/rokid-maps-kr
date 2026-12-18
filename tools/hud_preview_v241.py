#!/usr/bin/env python3
"""
v4.1 안경 HUD 예상화면 렌더러 (480x640) — 7장면.

v4.0 렌더러의 하단 3분할 HUD·미니맵을 그대로 쓰고, v4.1 에서 바뀐 점을 얹는다:
  · AR 셰브론 3개 → 5개
  · 도보 AR y 275~405 (발앞 보도), 차량 AR y 285~415 (주행 노면/차선 높이) — 하단 3분할(426.7)과 겹침 0
  · 스르륵 속도 더 천천히: 펄스 도보 2.0초·차량 1.9초, 보간 τ 340ms·슬라이드 380ms
  · 차량 AR 폭 축소(실제 차선폭) + 교차로 좌회전(turn_left)·우회전(turn_right) 셰브론 휘어짐
  · 교차로 통과 후 카메라 차선폭 비율(laneWidthScale)·차로 중심 오프셋(laneCenterOffset) 반영

장면:
  ① 도보 직진 — 5중 셰브론 (y 275~405)
  ② 도보 우회전 — 45° 휘어짐 (5중 셰브론)
  ③ 차량 직진 — 노면 높이 5중 셰브론 (y 285~415, 좁은 차선폭)
  ④ 교차로 우회전(turn_right) — 회전 곡선으로 휘어지는 5중 셰브론
  ⑤ 교차로 좌회전(turn_left) — 왼쪽 곡선으로 휘어지는 5중 셰브론
  ⑥ 교차로 통과 후 카메라 보정 — laneWidthScale 1.20 · laneCenterOffset +0.30 (오른쪽 차로로 넓고 치우침)
  ⑦ 차선변경(lane_right) 유도 — 기존 슬라이드·기울기 화살표 유지 (보정 반영)

사용: python3 tools/hud_preview_v241.py screenshots/preview_glasses_v4_1.png
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402
import hud_preview_v238 as v38   # noqa: E402
import hud_preview_v240 as v40   # noqa: E402

ACCENT = base.ACCENT
TOP_FRACTION = base.TOP_FRACTION

# HudRenderPolicy v4.1 상수와 같은 값 (640 기준)
WALK_AR_TOP_FRAC = 275.0 / 640.0
WALK_AR_BOTTOM_FRAC = 405.0 / 640.0
DRIVE_AR_TOP_FRAC = 285.0 / 640.0
DRIVE_AR_BOTTOM_FRAC = 415.0 / 640.0
DRIVE_AR_WIDTH_FRAC = 0.40
DRIVE_AR_MIN_WIDTH = 130.0
DRIVE_AR_MAX_WIDTH = 220.0
DRIVE_AR_OFFSET_FRAC = 0.35
DRIVE_AR_TURN_YAW_DEG = 38.0
DRIVE_AR_MAX_YAW_DEG = 60.0
AR_CHEVRON_COUNT = 5
AR_WALK_PULSE_PERIOD_MS = 2000
AR_DRIVE_PULSE_PERIOD_MS = 1900
AR_GREEN = (0, 255, 102)
UNDER_GREEN = (0, 136, 68)
DRIVE_AR_SLIDE_FRAC = 0.30
DRIVE_AR_TILT_DEG = 18.0

_rot = v40._rot
_polyline = v40._polyline
_alpha_col = v40._alpha_col
_chevron_path_points = v40._chevron_path_points


def font(size, bold=False):
    return base.font(size, bold=bold)


def _walk_geom(w, h):
    bw = max(120.0, min(220.0, w * 0.42))
    cy = h * (WALK_AR_TOP_FRAC + WALK_AR_BOTTOM_FRAC) / 2.0
    rw = bw
    rh = h * (WALK_AR_BOTTOM_FRAC - WALK_AR_TOP_FRAC)
    return cy, rw, rh


def _drive_geom(w, h):
    bw = max(DRIVE_AR_MIN_WIDTH, min(DRIVE_AR_MAX_WIDTH, w * DRIVE_AR_WIDTH_FRAC))
    cy = h * (DRIVE_AR_TOP_FRAC + DRIVE_AR_BOTTOM_FRAC) / 2.0
    rh = h * (DRIVE_AR_BOTTOM_FRAC - DRIVE_AR_TOP_FRAC)
    return cy, bw, rh


def draw_walk_ar(frame, rel_bearing_deg, phase, stroke_scale=1.0):
    """HudView.drawWalkArOverlay(v4.1: 5중 셰브론, y 275~405) 재현."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    cx = w / 2.0
    cy, rw, rh = _walk_geom(w, h)
    yaw_target = max(-60.0, min(60.0, rel_bearing_deg))
    straight = abs(rel_bearing_deg) <= 15.0
    yaw = yaw_target * 0.65
    bend = max(-1.0, min(1.0, yaw_target / 60.0))
    for i in range(AR_CHEVRON_COUNT):
        t = ((phase + i / AR_CHEVRON_COUNT) % 1.0)
        flow_alpha = max(0.0, math.sin(t * math.pi))
        y = rh * (0.30 - t * 0.56)
        half_w = rw * (0.44 - t * 0.16)
        depth = rh * (0.15 - t * 0.05)
        stroke_w = (3.4 - t * 0.4) if straight else (2.4 - t * 0.4)
        alpha = (1.0 if straight else 0.86) * (0.22 + 0.78 * flow_alpha)
        col = _alpha_col(alpha)
        pts = _chevron_path_points(half_w, y, depth, half_w * 0.52 * bend, cx, cy, yaw)
        _polyline(draw, pts, col, max(1, int(round(stroke_w * stroke_scale))))
        under_pts = _chevron_path_points(half_w, y + depth * 0.38, depth * 0.78,
                                         half_w * 0.52 * bend, cx, cy, yaw)
        _polyline(draw, under_pts, _alpha_col(alpha * 0.47, UNDER_GREEN), 1)


def draw_drive_chevrons(frame, phase, mode="straight", rel_bearing_deg=0.0,
                        width_scale=1.0, center_offset=0.0, stroke_scale=1.0):
    """HudView.drawDriveArOverlay(v4.1) — 직진·교차로 좌/우회전 공통 5중 셰브론."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    cy, rw, rh = _drive_geom(w, h)
    cx = w / 2.0 + rw * DRIVE_AR_OFFSET_FRAC * max(-1.0, min(1.0, center_offset))
    is_turn = mode in ("turn_left", "turn_right")
    if is_turn:
        sign = -1.0 if mode == "turn_left" else 1.0
        mag = abs(rel_bearing_deg)
        if not (mag >= 8.0):
            mag = DRIVE_AR_TURN_YAW_DEG
        mag = max(15.0, min(DRIVE_AR_MAX_YAW_DEG, mag))
        yaw = sign * mag
    else:
        yaw = 0.0
    bend = max(-1.0, min(1.0, yaw / DRIVE_AR_MAX_YAW_DEG)) if is_turn else 0.0
    rot_deg = yaw * 0.65 if is_turn else 0.0
    for i in range(AR_CHEVRON_COUNT):
        t = ((phase + i / AR_CHEVRON_COUNT) % 1.0)
        flow_alpha = max(0.0, math.sin(t * math.pi))
        y = rh * (0.30 - t * 0.56)
        half_w = rw * (0.44 - t * 0.16) * width_scale
        depth = rh * (0.14 - t * 0.045)
        stroke_w = (2.8 - t * 0.6) if is_turn else (2.4 - t * 0.6)
        alpha = 0.92 if is_turn else (0.20 + 0.80 * flow_alpha)
        pts = _chevron_path_points(half_w, y, depth, half_w * 0.52 * bend, cx, cy, rot_deg)
        _polyline(draw, pts, _alpha_col(alpha), max(1, int(round(stroke_w * stroke_scale))))


def draw_drive_lane_change(frame, side, rel_bearing_deg=0.0, phase=0.5,
                           width_scale=1.0, center_offset=0.0):
    """HudView.drawDriveArOverlay 차선변경(lane_left/lane_right) — v4.1 보정 포함."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    cy, rw, rh = _drive_geom(w, h)
    rw_s = rw * width_scale
    cx = w / 2.0 + rw * DRIVE_AR_OFFSET_FRAC * max(-1.0, min(1.0, center_offset))
    slide = side * DRIVE_AR_SLIDE_FRAC * rw
    slide_pulse = slide + math.sin(phase * 2 * math.pi) * rw * 0.02
    rel_bias = max(-25.0, min(25.0, rel_bearing_deg)) * 0.25
    tilt = side * DRIVE_AR_TILT_DEG + rel_bias
    breathe = 0.88 + 0.12 * math.sin(phase * 2 * math.pi)
    a = 0.85 * breathe
    col = _alpha_col(a)
    inner_col = _alpha_col(a * (150.0 / 255.0))
    ax = cx + slide_pulse
    pivot_y = cy + rh * 0.30
    shaft_half = rw_s * 0.085
    shaft_bottom = rh * 0.40
    neck_y = -rh * 0.22
    tip_y = -rh * 0.46
    head_half = rw_s * 0.20
    local = [
        (0.0, tip_y), (head_half, neck_y), (shaft_half, neck_y), (shaft_half, shaft_bottom),
        (-shaft_half, shaft_bottom), (-shaft_half, neck_y), (-head_half, neck_y), (0.0, tip_y),
    ]
    pts = [_rot(ax + px, pivot_y + (py - rh * 0.30), ax, pivot_y, tilt) for (px, py) in local]
    _polyline(draw, pts, col, 2)
    cl0 = _rot(ax, pivot_y + (shaft_bottom - rh * 0.04 - rh * 0.30), ax, pivot_y, tilt)
    cl1 = _rot(ax, pivot_y + (neck_y - rh * 0.30), ax, pivot_y, tilt)
    for k in range(0, 6, 2):
        p0 = (cl0[0] + (cl1[0] - cl0[0]) * k / 6, cl0[1] + (cl1[1] - cl0[1]) * k / 6)
        p1 = (cl0[0] + (cl1[0] - cl0[0]) * (k + 1) / 6, cl0[1] + (cl1[1] - cl0[1]) * (k + 1) / 6)
        draw.line([p0, p1], fill=inner_col, width=1)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_glasses_v4_1.png"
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

    # ① 도보 직진 — 5중 셰브론, y 275~405, 펄스 위상 0.35 (5개가 고르게 흐름)
    f1 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="straight", distance_text="80m",
        road_text="수산물회센타까지 80m", icon="walk",
    )
    v38.repaint_mini(f1, 480, 640, c, r_walk, walking=True)
    draw_walk_ar(f1, 0.0, 0.10)

    # ② 도보 우회전 — 45° 휘어짐
    f2 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="right", distance_text="우회전",
        road_text="수산물회센타까지 65m", icon="walk",
    )
    v38.repaint_mini(f2, 480, 640, c, r_walk, walking=True)
    draw_walk_ar(f2, 45.0, 0.55)

    # ③ 차량 직진 — 노면 높이 y 285~415, 좁은 차선폭 5중 셰브론
    f3 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=48, limit=60, over=False, eta_text="21:58",
        maneuver="straight", distance_text="320m",
        road_text="서곶로", icon="car",
    )
    draw_drive_chevrons(f3, 0.10, mode="straight")

    # ④ 교차로 우회전(turn_right) — 회전 곡선으로 휘어지는 5중 셰브론 (+38°)
    f4 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=42, limit=60, over=False, eta_text="21:58",
        maneuver="right", distance_text="80m",
        road_text="우회전 · 2차로", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    draw_drive_chevrons(f4, 0.42, mode="turn_right", rel_bearing_deg=12.0)

    # ⑤ 교차로 좌회전(turn_left) — 왼쪽 곡선 (-38°)
    f5 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=38, limit=50, over=False, eta_text="21:59",
        maneuver="left", distance_text="120m",
        road_text="좌회전 · 1차로", icon="car",
        lanes=("L", "L", "S", "-"),
    )
    draw_drive_chevrons(f5, 0.58, mode="turn_left", rel_bearing_deg=-10.0)

    # ⑥ 교차로 통과 후 카메라 차선폭·중심 보정 — laneWidthScale 1.20 · laneCenterOffset +0.30
    f6 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=46, limit=60, over=False, eta_text="21:58",
        maneuver="straight", distance_text="300m",
        road_text="차선폭 1.20 · 중심 +0.30", icon="car",
    )
    draw_drive_chevrons(f6, 0.10, mode="straight", width_scale=1.20, center_offset=0.30)

    # ⑦ 차선변경(lane_right) 유도 — 기존 슬라이드·기울기 화살표 유지 (보정 폭 1.10)
    f7 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=44, limit=60, over=False, eta_text="21:58",
        maneuver="slight right", distance_text="70m",
        road_text="차선변경 유도", icon="car",
        lanes=("S", "S", "SR", "-"),
    )
    draw_drive_lane_change(f7, +1, rel_bearing_deg=10.0, phase=0.5, width_scale=1.10)

    items = [
        (f1, "① 도보 직진 — 5중 셰브론 (y 275~405, 펄스 2.0초, τ 340ms)"),
        (f2, "② 도보 우회전 — 45° 휘어짐 (5중 셰브론, 하단 3분할 겹침 0)"),
        (f3, "③ 차량 직진 — 노면 높이 y 285~415 · 좁은 차선폭 5중 셰브론 (펄스 1.9초)"),
        (f4, "④ 교차로 우회전(turn_right) — 회전 곡선으로 스르륵 휘어지는 5중 셰브론"),
        (f5, "⑤ 교차로 좌회전(turn_left) — 왼쪽 곡선으로 휘어지는 5중 셰브론"),
        (f6, "⑥ 교차로 통과 후 카메라 보정 — laneWidthScale 1.20 · laneCenterOffset +0.30"),
        (f7, "⑦ 차선변경(lane_right) 유도 — 기존 슬라이드·기울기 화살표 유지"),
    ]

    # ── 화소 검증 ────────────────────────────────────────────────────────
    w, h = 480, 640
    top_h = int(h * TOP_FRACTION)  # 426
    walk_top, walk_bot = int(h * WALK_AR_TOP_FRAC), int(h * WALK_AR_BOTTOM_FRAC)
    drive_top, drive_bot = int(h * DRIVE_AR_TOP_FRAC), int(h * DRIVE_AR_BOTTOM_FRAC)
    assert walk_bot < top_h and drive_bot < top_h, "AR 밴드가 3분할 띠를 넘는다"

    def ar_mask(frame):
        a = np.asarray(frame)[:top_h, :, :].astype(int)
        return (a[..., 1] >= 90) & (a[..., 0] <= 20) & (a[..., 2] >= 30) & (a[..., 2] <= 140)

    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[top_h:, :, :].max()) > 0, f"frame {idx}: 하단 1/3 이 비어 있다"
        m = ar_mask(frame)
        ys, xs = np.where(m)
        assert len(ys) > 150, f"frame {idx}: AR 화소 부족 {len(ys)}"
        # AR 밴드 밖 상단 2/3 는 완전 검정(허용: AR 밴드만)
        band_top, band_bot = (walk_top, walk_bot) if idx < 2 else (drive_top, drive_bot)
        band = np.zeros((top_h, w), dtype=bool)
        band[max(0, band_top - 8):min(top_h, band_bot + 4), :] = True
        assert not m[~band].any(), f"frame {idx}: AR 밴드 밖({band_top}~{band_bot})에 화소가 있다"
        # v4.0(y≤330)보다 아래로 내려왔다 — AR 최하단이 3분할 바로 위까지 내려온다
        assert int(ys.max()) > 330, f"frame {idx}: AR 이 위에 남아 있다 (max y={int(ys.max())})"
        assert int(ys.max()) < top_h, f"frame {idx}: AR 이 3분할 띠를 넘었다"

    # ① 5중 셰브론 — 중심 세로줄에서 5개 띠가 떨어진다
    def center_clusters(frame):
        a = np.asarray(frame)[:top_h, :, :].astype(int)
        m = (a[..., 1] >= 90) & (a[..., 0] <= 20) & (a[..., 2] >= 30) & (a[..., 2] <= 140)
        col = m[:, 240 - 3:240 + 4].any(axis=1)
        count, inside = 0, False
        for v in col:
            if v and not inside:
                count += 1
                inside = True
            elif not v:
                inside = False
        return count

    for idx in (0, 2, 5):
        n = center_clusters(items[idx][0])
        assert n == AR_CHEVRON_COUNT, f"frame {idx}: 셰브론 개수 {n} != {AR_CHEVRON_COUNT}"

    def centroid(frame):
        m = ar_mask(frame)
        ys, xs = np.where(m)
        return float(xs.mean()), float(ys.mean())

    c1x, _ = centroid(f1)
    c2x, _ = centroid(f2)
    assert c2x > c1x + 4, f"② AR 화살표가 오른쪽으로 회전하지 않음 ({c2x:.1f} vs {c1x:.1f})"

    c3x, _ = centroid(f3)
    c4x, _ = centroid(f4)
    c5x, _ = centroid(f5)
    assert c4x > c3x + 2, f"④ turn_right AR 이 오른쪽으로 휘지 않음 ({c4x:.1f} vs {c3x:.1f})"
    assert c5x < c3x - 2, f"⑤ turn_left AR 이 왼쪽으로 휘지 않음 ({c5x:.1f} vs {c3x:.1f})"

    # ⑥ 보정: 수평 이동 + 폭 증가
    c6x, c6y = centroid(f6)
    assert c6x > c3x + 12, f"⑥ 중심 보정(+)이 오른쪽으로 옮기지 않음 ({c6x:.1f} vs {c3x:.1f})"
    m3, m6 = ar_mask(f3), ar_mask(f6)
    span3 = np.where(m3)[1].max() - np.where(m3)[1].min()
    span6 = np.where(m6)[1].max() - np.where(m6)[1].min()
    assert span6 > span3 + 10, f"⑥ 차선폭 보정(1.20)이 폭을 키우지 않음 ({span6} vs {span3})"

    # ⑦ 차선변경 유도 화살표는 오른쪽에
    c7x, _ = centroid(f7)
    assert c7x > 240 + 15, f"⑦ 우측 차선변경 화살표가 오른쪽에 없다 ({c7x:.1f})"

    # 하단 3분할 유지(회귀)
    for idx in (0, 2, 5, 6):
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
    print(f"pixel check OK — 7 frames, 5 chevrons, walk band {walk_top}~{walk_bot}, drive band {drive_top}~{drive_bot}, "
          f"turn R/L centroids {c4x:.1f}/{c5x:.1f}, lane-calib x={c6x:.1f} span {span3}→{span6}")


if __name__ == "__main__":
    main()
