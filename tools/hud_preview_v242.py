#!/usr/bin/env python3
"""
v4.2 안경 HUD 예상화면 렌더러 (480x640) — 7장면.

v4.1 렌더러의 하단 3분할 HUD·미니맵을 그대로 쓰고, v4.2 에서 바뀐 AR 을 얹는다:
  · 도보 AR: 얇은 선 5중 셰브론 → **두꺼운 입체(이중 테두리 띠) 원근 5중 셰브론**
    (가까운 발앞은 크고 두껍고 선명하게, 먼 곳은 작고 얇고 은은하게, 2.0초 주기 흐름)
  · 도보 목적지 80m 이내: 5중 셰브론 끝 원근 지점에 **원형 타겟 링 + 핀 아이콘**
  · 차량 AR: 노면 영역(y 285~415) 양쪽 경계에 **차선폭 사다리꼴 가이드 레일(╱   ╲)**
    (laneWidthScale·laneCenterOffset 반영) — 직진은 레일 안 5중 셰브론
  · 교차로 좌/우회전(turn_left/turn_right): **가로 연속 셰브론 `<<<<<` / `>>>>>`** 5개가
    가까운 쪽 크게 → 먼 쪽 작게 원근감 있게 스르륵 흐르고, 레일 안에 회전 아이콘+남은 거리
  · 차선변경(lane_right): 기존 슬라이드·기울기 유도 화살표 유지 (+ 사다리꼴 레일)

장면:
  ① 도보 직진 — 두꺼운 입체 이중 테두리 5중 셰브론 (y 275~405)
  ② 도보 우회전 — 45° 휘어짐 (입체 5중 셰브론)
  ③ 도보 목적지 68m — 원형 타겟 링 + 핀 (상단 핀 영역) + 아래 입체 5중 셰브론
  ④ 차량 직진 — 사다리꼴 레일 + 레일 안 5중 셰브론 (y 285~415)
  ⑤ 차량 교차로 좌회전(turn_left) — 가로 연속 셰브론 `<<<<<` + 레일 안 회전 아이콘·80m
  ⑥ 차량 교차로 우회전(turn_right) — 가로 연속 셰브론 `>>>>>` + 레일 안 회전 아이콘·120m
  ⑦ 차선변경(lane_right) 유도 — 레일 + 기존 슬라이드·기울기 화살표

사용: python3 tools/hud_preview_v242.py screenshots/preview_glasses_v4_2.png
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

# HudRenderPolicy v4.2 상수와 같은 값 (640 기준)
WALK_AR_TOP_FRAC = 275.0 / 640.0
WALK_AR_BOTTOM_FRAC = 405.0 / 640.0
DRIVE_AR_TOP_FRAC = 285.0 / 640.0
DRIVE_AR_BOTTOM_FRAC = 415.0 / 640.0
DRIVE_AR_WIDTH_FRAC = 0.40
DRIVE_AR_MIN_WIDTH = 130.0
DRIVE_AR_MAX_WIDTH = 220.0
DRIVE_AR_OFFSET_FRAC = 0.35
DRIVE_AR_SLIDE_FRAC = 0.30
DRIVE_AR_TILT_DEG = 18.0
AR_CHEVRON_COUNT = 5
AR_WALK_PULSE_PERIOD_MS = 2000
AR_DRIVE_PULSE_PERIOD_MS = 1900
AR_GREEN = (0, 255, 102)
UNDER_GREEN = (0, 136, 68)

# v4.2 도보 입체 셰브론
WALK_AR_BAND_NEAR_FRAC = 0.065
WALK_AR_BAND_FAR_FRAC = 0.022
WALK_AR_FAR_ALPHA = 0.55
WALK_AR_PIN_ZONE_FRAC = 0.34

# v4.2 차량 사다리꼴 레일 · 가로 연속 셰브론
DRIVE_RAIL_TOP_HALF_FRAC = 0.345
DRIVE_RAIL_BOTTOM_HALF_FRAC = 0.55
DRIVE_TURN_CHEVRON_COUNT = 5
DRIVE_TURN_ROW_CENTER_FRAC = 0.32
DRIVE_TURN_ROW_HALF_FRAC = 0.62
DRIVE_TURN_CHEVRON_MIN_SCALE = 0.55
DRIVE_TURN_CHEVRON_HALF_H_FRAC = 0.115
DRIVE_TURN_CHEVRON_HALF_W_FRAC = 0.075
DRIVE_TURN_INFO_CENTER_FRAC = 0.68

_rot = v40._rot
_polyline = v40._polyline
_alpha_col = v40._alpha_col
_chevron_path_points = v40._chevron_path_points


def font(size, bold=False):
    return base.font(size, bold=bold)


def _walk_base_geom(w, h):
    bw = max(120.0, min(220.0, w * 0.42))
    top = h * WALK_AR_TOP_FRAC
    bottom = h * WALK_AR_BOTTOM_FRAC
    return bw, top, bottom


def _walk_chev_geom(w, h, show_pin):
    bw, top, bottom = _walk_base_geom(w, h)
    base_rh = bottom - top
    chev_top = top + base_rh * WALK_AR_PIN_ZONE_FRAC if show_pin else top
    return bw, chev_top, bottom, base_rh


def _drive_geom(w, h):
    bw = max(DRIVE_AR_MIN_WIDTH, min(DRIVE_AR_MAX_WIDTH, w * DRIVE_AR_WIDTH_FRAC))
    top = h * DRIVE_AR_TOP_FRAC
    bottom = h * DRIVE_AR_BOTTOM_FRAC
    return bw, top, bottom


def _walk_band(frame, cx, cy, yaw, half_w, y, depth, bend_x, thickness, alpha, brightness):
    """HudView.drawWalkChevronBand 재현 — 그림자 + 두꺼운 띠 채움 + 위·아래 이중 테두리."""
    draw = ImageDraw.Draw(frame)
    a = max(0.0, min(1.0, alpha))
    if a <= 0.01:
        return
    b = max(0.0, min(1.0, brightness))
    half = thickness * 0.5

    # 1) 바닥 그림자
    shadow_pts = _chevron_path_points(half_w, y, depth, bend_x, cx, cy, yaw)
    shadow_pts = [(px, py + thickness * 0.45 + depth * 0.12) for (px, py) in shadow_pts]
    _polyline(draw, shadow_pts, _alpha_col(a * (85.0 / 255.0), UNDER_GREEN), max(1, int(round(thickness * 0.9))))

    # 2) 두꺼운 띠 채움
    center_pts = _chevron_path_points(half_w, y, depth, bend_x, cx, cy, yaw)
    _polyline(draw, center_pts, _alpha_col(a * (150.0 / 255.0), AR_GREEN), max(1, int(round(thickness))))

    # 3) 이중 테두리 — 위(밝고 굵게) · 아래(조금 얇게)
    top_pts = _chevron_path_points(half_w, y - half, depth, bend_x, cx, cy, yaw)
    bottom_pts = _chevron_path_points(half_w, y + half, depth, bend_x, cx, cy, yaw)
    _polyline(draw, bottom_pts, _alpha_col(a * b * (190.0 / 255.0), AR_GREEN),
              max(1, int(round(max(1.1, thickness * 0.16)))))
    _polyline(draw, top_pts, _alpha_col(a * b, AR_GREEN),
              max(1, int(round(max(1.3, thickness * 0.24)))))


def draw_walk_ar(frame, rel_bearing_deg, phase, show_pin=False):
    """HudView.drawWalkArOverlay(v4.2: 두꺼운 입체 이중 테두리 5중 셰브론) 재현."""
    w, h = frame.size
    cx = w / 2.0
    rw, top, bottom, base_rh = _walk_chev_geom(w, h, show_pin)
    rh = bottom - top
    cy = (top + bottom) / 2.0
    yaw_target = max(-60.0, min(60.0, rel_bearing_deg))
    straight = abs(rel_bearing_deg) <= 15.0
    yaw = yaw_target * 0.65
    bend = max(-1.0, min(1.0, yaw_target / 60.0))
    for i in range(AR_CHEVRON_COUNT):
        t = ((phase + i / float(AR_CHEVRON_COUNT)) % 1.0)
        flow_alpha = max(0.0, math.sin(t * math.pi))
        y = rh * (0.30 - t * 0.56)
        half_w = rw * (0.44 - t * 0.16)
        depth = rh * (0.17 - t * 0.08)
        thickness = base_rh * (WALK_AR_BAND_NEAR_FRAC + (WALK_AR_BAND_FAR_FRAC - WALK_AR_BAND_NEAR_FRAC) * t)
        alpha = (1.0 if straight else 0.86) * (0.22 + 0.78 * flow_alpha) * (1.0 - (1.0 - WALK_AR_FAR_ALPHA) * t)
        brightness = 1.0 if straight else 0.86
        _walk_band(frame, cx, cy, yaw, half_w, y, depth, half_w * 0.52 * bend, thickness, alpha, brightness)


def draw_walk_dest_pin(frame):
    """HudView.drawWalkDestPin — 원형 타겟 링(납작한 타원) + 핀 아이콘."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    bw, base_top, base_bottom = _walk_base_geom(w, h)
    base_rh = base_bottom - base_top
    cx = w / 2.0
    cy = base_top + base_rh * WALK_AR_PIN_ZONE_FRAC * 0.66
    ring_r = max(8.0, min(16.0, min(bw * 0.075, base_rh * 0.105)))
    pin_r = ring_r * 0.5
    rx, ry = ring_r, ring_r * 0.55

    # 바깥 링 + 안쪽 링 + 중심 점
    draw.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], outline=_alpha_col(1.0), width=2)
    draw.ellipse([cx - rx * 0.55, cy - ry * 0.55, cx + rx * 0.55, cy + ry * 0.55],
                 outline=_alpha_col(190.0 / 255.0), width=1)
    dot_r = max(1.8, ring_r * 0.14)
    draw.ellipse([cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r], fill=_alpha_col(1.0))

    # 핀 아이콘 — 머리 원 + 꼬리 삼각형 + 가운데 검은 구멍
    tip_y = cy - ry
    head_cy = tip_y - pin_r * 1.65
    draw.ellipse([cx - pin_r, head_cy - pin_r, cx + pin_r, head_cy + pin_r], fill=_alpha_col(1.0))
    draw.polygon([
        (cx - pin_r * 0.82, head_cy + pin_r * 0.48),
        (cx, tip_y),
        (cx + pin_r * 0.82, head_cy + pin_r * 0.48),
    ], fill=_alpha_col(1.0))
    hole = pin_r * 0.42
    draw.ellipse([cx - hole, head_cy - hole, cx + hole, head_cy + hole], fill=(0, 0, 0))


def _drive_center(w, rw, center_offset):
    return w / 2.0 + rw * DRIVE_AR_OFFSET_FRAC * max(-1.0, min(1.0, center_offset))


def draw_drive_rail(frame, width_scale=1.0, center_offset=0.0):
    """HudView.drawDriveArRail — 위가 좁고 아래가 넓은 사다리꼴 가이드 레일(얇은 #00FF66)."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    rw, top, bottom = _drive_geom(w, h)
    rw_scaled = rw * width_scale
    cx = _drive_center(w, rw, center_offset)
    top_half = rw_scaled * DRIVE_RAIL_TOP_HALF_FRAC
    bottom_half = rw_scaled * DRIVE_RAIL_BOTTOM_HALF_FRAC
    corner = (bottom - top) * 0.14
    pts = [
        (cx - bottom_half, bottom),
        (cx - top_half, top + corner),
        (cx - top_half + corner * 0.3, top + corner * 0.3),
        (cx - top_half + corner, top),
        (cx + top_half - corner, top),
        (cx + top_half - corner * 0.3, top + corner * 0.3),
        (cx + top_half, top + corner),
        (cx + bottom_half, bottom),
    ]
    _polyline(draw, pts, _alpha_col(52.0 / 255.0), 4)
    _polyline(draw, pts, _alpha_col(205.0 / 255.0), 2)
    # 가까운 쪽 바닥 양 모서리의 짧은 기준선(사다리꼴 밑변 느낌)
    foot_col = _alpha_col(120.0 / 255.0)
    draw.line([(cx - bottom_half, bottom - 0.5), (cx - bottom_half * 0.72, bottom - 0.5)], fill=foot_col, width=1)
    draw.line([(cx + bottom_half * 0.72, bottom - 0.5), (cx + bottom_half, bottom - 0.5)], fill=foot_col, width=1)


def draw_drive_straight(frame, phase, width_scale=1.0, center_offset=0.0):
    """HudView.drawDriveArOverlay(직진) — 사다리꼴 레일 + 레일 안 흐르는 5중 셰브론."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    rw, top, bottom = _drive_geom(w, h)
    rh = bottom - top
    cy = (top + bottom) / 2.0
    rw_scaled = rw * width_scale
    cx = _drive_center(w, rw, center_offset)
    draw_drive_rail(frame, width_scale, center_offset)
    for i in range(AR_CHEVRON_COUNT):
        t = ((phase + i / float(AR_CHEVRON_COUNT)) % 1.0)
        flow_alpha = max(0.0, math.sin(t * math.pi))
        y = rh * (0.30 - t * 0.56)
        half_w = rw * (0.44 - t * 0.16) * width_scale
        depth = rh * (0.14 - t * 0.045)
        stroke_w = 2.4 - t * 0.6
        alpha = 0.20 + 0.80 * flow_alpha
        pts = _chevron_path_points(half_w, y, depth, 0.0, cx, cy, 0.0)
        _polyline(draw, pts, _alpha_col(alpha), max(1, int(round(stroke_w))))


def draw_drive_turn(frame, mode, phase, dist_text="80m", rel_bearing_deg=0.0,
                    width_scale=1.0, center_offset=0.0):
    """HudView.drawDriveTurnChevrons + drawDriveTurnInfo — 가로 연속 셰브론 + 레일 안 회전 아이콘·거리."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    rw, top, bottom = _drive_geom(w, h)
    rh = bottom - top
    rw_scaled = rw * width_scale
    cx = _drive_center(w, rw, center_offset)
    draw_drive_rail(frame, width_scale, center_offset)

    sign = -1.0 if mode == "turn_left" else 1.0
    mag = abs(rel_bearing_deg)
    if not (mag >= 8.0):
        mag = 38.0
    mag = max(15.0, min(60.0, mag))
    yaw = sign * mag
    row_cy = top + rh * DRIVE_TURN_ROW_CENTER_FRAC
    info_cy = top + rh * DRIVE_TURN_INFO_CENTER_FRAC
    half_span = rw_scaled * DRIVE_TURN_ROW_HALF_FRAC
    tilt = yaw * 0.12

    for i in range(DRIVE_TURN_CHEVRON_COUNT):
        t = ((phase + i / float(DRIVE_TURN_CHEVRON_COUNT)) % 1.0)
        flow_alpha = max(0.0, math.sin(t * math.pi))
        if mode == "turn_left":
            x = cx + half_span - 2.0 * half_span * t
            d = -1.0
        else:
            x = cx - half_span + 2.0 * half_span * t
            d = 1.0
        scale_s = 1.0 - (1.0 - DRIVE_TURN_CHEVRON_MIN_SCALE) * t
        half_h = rh * DRIVE_TURN_CHEVRON_HALF_H_FRAC * scale_s
        half_w = rw_scaled * DRIVE_TURN_CHEVRON_HALF_W_FRAC * scale_s
        alpha = 0.18 + 0.82 * flow_alpha
        local = [
            (x - d * half_w, row_cy - half_h),
            (x + d * half_w, row_cy),
            (x - d * half_w, row_cy + half_h),
        ]
        pts = [_rot(px, py, cx, row_cy, tilt) for (px, py) in local]
        _polyline(draw, pts, _alpha_col(alpha * (90.0 / 255.0)), max(1, int(round(6.2 * scale_s))))
        _polyline(draw, pts, _alpha_col(alpha), max(1, int(round(2.6 * scale_s))))

    # 레일 안 회전 아이콘 + 남은 거리
    kind = "left" if mode == "turn_left" else "right"
    icon_size = 22.0
    gap = 7.0
    text_font = font(20, bold=True)
    text_w = draw.textlength(dist_text, font=text_font) if dist_text else 0.0
    group_w = icon_size + (gap + text_w if text_w > 0 else 0.0)
    start_x = cx - group_w / 2.0
    base.draw_maneuver(draw, start_x + icon_size / 2.0, info_cy, icon_size, kind, AR_GREEN)
    if text_w > 0:
        draw.text((start_x + icon_size + gap, info_cy), dist_text, fill=AR_GREEN, font=text_font, anchor="lm")


def draw_drive_lane_change(frame, side, rel_bearing_deg=0.0, phase=0.5,
                           width_scale=1.0, center_offset=0.0):
    """HudView.drawDriveArOverlay 차선변경(lane_right) — 기존 슬라이드·기울기 화살표 + 사다리꼴 레일."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    rw, top, bottom = _drive_geom(w, h)
    rh = bottom - top
    cy = (top + bottom) / 2.0
    rw_s = rw * width_scale
    cx = _drive_center(w, rw, center_offset)
    draw_drive_rail(frame, width_scale, center_offset)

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
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_glasses_v4_2.png"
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

    # ① 도보 직진 — 두꺼운 입체 이중 테두리 5중 셰브론
    f1 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="straight", distance_text="80m",
        road_text="수산물회센타까지 80m", icon="walk",
    )
    v38.repaint_mini(f1, 480, 640, c, r_walk, walking=True)
    draw_walk_ar(f1, 0.0, 0.10)

    # ② 도보 우회전 — 45° 휘어짐 (입체 5중 셰브론)
    f2 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="right", distance_text="우회전",
        road_text="수산물회센타까지 65m", icon="walk",
    )
    v38.repaint_mini(f2, 480, 640, c, r_walk, walking=True)
    draw_walk_ar(f2, 45.0, 0.55)

    # ③ 도보 목적지 근접(68m ≤ 80m) — 원형 타겟 링 + 핀 + 아래 입체 5중 셰브론
    f3 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="straight", distance_text="68m",
        road_text="수산물회센타까지 68m", icon="walk",
    )
    v38.repaint_mini(f3, 480, 640, c, r_walk, walking=True)
    draw_walk_dest_pin(f3)
    draw_walk_ar(f3, 0.0, 0.20, show_pin=True)

    # ④ 차량 직진 — 사다리꼴 레일 + 레일 안 5중 셰브론
    f4 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=48, limit=60, over=False, eta_text="21:58",
        maneuver="straight", distance_text="320m",
        road_text="서곶로", icon="car",
    )
    draw_drive_straight(f4, 0.10)

    # ⑤ 차량 교차로 좌회전(turn_left) — 가로 연속 셰브론 <<<<<
    f5 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=38, limit=50, over=False, eta_text="21:59",
        maneuver="left", distance_text="120m",
        road_text="좌회전 · 1차로", icon="car",
        lanes=("L", "L", "S", "-"),
    )
    draw_drive_turn(f5, "turn_left", 0.12, dist_text="80m", rel_bearing_deg=-10.0)

    # ⑥ 차량 교차로 우회전(turn_right) — 가로 연속 셰브론 >>>>>
    f6 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=42, limit=60, over=False, eta_text="21:58",
        maneuver="right", distance_text="80m",
        road_text="우회전 · 2차로", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    draw_drive_turn(f6, "turn_right", 0.42, dist_text="120m", rel_bearing_deg=12.0)

    # ⑦ 차선변경(lane_right) 유도 — 사다리꼴 레일 + 기존 슬라이드·기울기 화살표
    f7 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=44, limit=60, over=False, eta_text="21:58",
        maneuver="slight right", distance_text="70m",
        road_text="차선변경 유도", icon="car",
        lanes=("S", "S", "SR", "-"),
    )
    draw_drive_lane_change(f7, +1, rel_bearing_deg=10.0, phase=0.5, width_scale=1.0)

    items = [
        (f1, "① 도보 직진 — 두꺼운 입체 이중 테두리 5중 셰브론 (가까움 두껍고 선명 · 먼 곳 얇고 은은)"),
        (f2, "② 도보 우회전 — 45° 휘어짐 (입체 5중 셰브론, 하단 3분할 겹침 0)"),
        (f3, "③ 도보 목적지 68m — 원형 타겟 링 + 핀 (상단 핀 영역) + 아래 입체 5중 셰브론"),
        (f4, "④ 차량 직진 — 차선폭 사다리꼴 레일(╱ ╲) + 레일 안 흐르는 5중 셰브론"),
        (f5, "⑤ 교차로 좌회전(turn_left) — 가로 연속 셰브론 <<<<< + 레일 안 회전 아이콘·80m"),
        (f6, "⑥ 교차로 우회전(turn_right) — 가로 연속 셰브론 >>>>> + 레일 안 회전 아이콘·120m"),
        (f7, "⑦ 차선변경(lane_right) 유도 — 사다리꼴 레일 + 기존 슬라이드·기울기 화살표 유지"),
    ]

    # ── 화소 검증 ────────────────────────────────────────────────────────
    w, h = 480, 640
    top_h = int(h * TOP_FRACTION)  # 426
    walk_top, walk_bot = int(h * WALK_AR_TOP_FRAC), int(h * WALK_AR_BOTTOM_FRAC)
    drive_top, drive_bot = int(h * DRIVE_AR_TOP_FRAC), int(h * DRIVE_AR_BOTTOM_FRAC)
    assert walk_bot < top_h and drive_bot < top_h, "AR 밴드가 3분할 띠를 넘는다"

    def ar_mask(frame):
        a = np.asarray(frame)[:top_h, :, :].astype(int)
        return (a[..., 1] >= 50) & (a[..., 0] <= 20) & (a[..., 2] >= 15) & (a[..., 2] <= 160)

    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[top_h:, :, :].max()) > 0, f"frame {idx}: 하단 1/3 이 비어 있다"
        m = ar_mask(frame)
        ys, xs = np.where(m)
        assert len(ys) > 150, f"frame {idx}: AR 화소 부족 {len(ys)}"
        band_top, band_bot = (walk_top, walk_bot) if idx < 3 else (drive_top, drive_bot)
        band = np.zeros((top_h, w), dtype=bool)
        # v4.2: 입체 띠 그림자·회전(45°)으로 아래로 몇 px 더 내려온다 — 3분할(426)까지는 닿지 않는다
        band[max(0, band_top - 8):min(top_h, band_bot + 9), :] = True
        assert not m[~band].any(), f"frame {idx}: AR 밴드 밖({band_top}~{band_bot})에 화소가 있다"
        assert int(ys.max()) < top_h, f"frame {idx}: AR 이 3분할 띠를 넘었다"

    # ① 도보 입체 셰브론: 중심 세로줄에서 가까운(아래) 셰브론 띠가 먼(위) 셰브론보다 두껍다
    from PIL import Image as _Image
    col_g = np.asarray(f1)[:top_h, 239:242, 1].max(axis=1).astype(int)

    def chev_span_at(t):
        yc = 340.0 + 130.0 * (0.30 - 0.56 * t)
        dp = 130.0 * (0.17 - 0.08 * t)
        tip = yc - dp * 1.6
        th = 130.0 * (WALK_AR_BAND_NEAR_FRAC + (WALK_AR_BAND_FAR_FRAC - WALK_AR_BAND_NEAR_FRAC) * t)
        lo = max(0, int(tip - th * 0.7 - 3))
        hi = min(top_h, int(tip + th * 0.7 + 5))
        rows = [yy for yy in range(lo, hi) if col_g[yy] >= 30]
        return (max(rows) - min(rows) + 1) if rows else 0

    span_near = chev_span_at(0.1)
    span_far = chev_span_at(0.9)
    assert span_near > span_far * 1.6, f"① 입체 셰브론 원근이 약하다 (near {span_near}px vs far {span_far}px)"
    near_cnt, far_cnt = span_near, span_far

    # ② 우회전: 화살표가 오른쪽으로 휘어 중심이 이동
    def centroid(frame):
        m = ar_mask(frame)
        ys, xs = np.where(m)
        return float(xs.mean()), float(ys.mean())

    m1 = ar_mask(f1)
    c1x, _ = centroid(f1)
    c2x, _ = centroid(f2)
    assert c2x > c1x + 1.5, f"② AR 화살표가 오른쪽으로 회전하지 않음 ({c2x:.1f} vs {c1x:.1f})"
    # 휘어짐(회전 29° + bend) 확인: 아래쪽 띠가 오른쪽으로 쏠린다
    m2 = ar_mask(f2)
    bot1 = np.where(m1[345:365])[1]
    bot2 = np.where(m2[345:365])[1]
    assert bot2.size > 0 and float(bot2.mean()) > float(bot1.mean()) + 8.0, \
        f"② 도보 우회전 셰브론이 오른쪽으로 휘지 않음 ({bot2.mean():.1f} vs {bot1.mean():.1f})"

    # ③ 목적지 핀: 핀 영역(상단 34%)에 링+핀이 있고, 링 아래 ↔ 셰브론 위 사이에 빈 틈이 있다(겹침 0)
    bw_walk = max(120.0, min(220.0, w * 0.42))
    base_top = h * WALK_AR_TOP_FRAC
    base_rh = h * WALK_AR_BOTTOM_FRAC - base_top
    pin_cy = base_top + base_rh * WALK_AR_PIN_ZONE_FRAC * 0.66
    ring_r = max(8.0, min(16.0, min(bw_walk * 0.075, base_rh * 0.105)))
    ring_bottom = pin_cy + ring_r * 0.55
    chev_top = base_top + base_rh * WALK_AR_PIN_ZONE_FRAC
    m3 = ar_mask(f3)
    pin_zone_px = int(m3[walk_top:int(chev_top) + 1].sum())
    assert pin_zone_px > 250, f"③ 목적지 핀 화소 부족 ({pin_zone_px})"
    gap_rows = m3[int(ring_bottom) + 2:int(chev_top) - 1]
    assert not gap_rows.any(), "③ 원형 타겟 링과 셰브론이 겹친다 (겹침 0 위반)"
    # 핀 영역 위쪽에 핀 머리(꼭대기 ≥ 도보 AR 위 경계)가 들어와야 한다
    pin_head_rows = np.where(m3[walk_top:int(pin_cy)])[0]
    assert pin_head_rows.size > 0, "③ 핀 머리가 AR 영역 위쪽 경계 안에 없다"

    # ④ 차량 직진: 사다리꼴 레일 — 아래가 위보다 넓다
    m4 = ar_mask(f4)
    row_bottom = np.where(m4[410])[0]
    row_top = np.where(m4[287])[0]
    assert len(row_bottom) > 0 and len(row_top) > 0, "④ 레일 화소가 없다"
    span_bottom = int(row_bottom.max() - row_bottom.min())
    span_top = int(row_top.max() - row_top.min())
    assert span_bottom > span_top + 40, f"④ 사다리꼴 레일이 아니다 (bottom {span_bottom} vs top {span_top})"
    # 레일 좌우 대칭(중심 오프셋 0)
    assert abs((row_bottom.min() + row_bottom.max()) / 2.0 - 240) < 3.0
    # 레일 안 5중 셰브론(중심 세로줄 클러스터)
    def center_clusters(frame):
        a = np.asarray(frame)[:top_h, :, :].astype(int)
        m = (a[..., 1] >= 50) & (a[..., 0] <= 20) & (a[..., 2] >= 15) & (a[..., 2] <= 160)
        col = m[:, 240 - 2:240 + 3].any(axis=1)
        count, inside = 0, False
        for v in col:
            if v and not inside:
                count += 1
                inside = True
            elif not v:
                inside = False
        return count

    # ⑤⑥ 가로 연속 셰브론: 좌회전은 왼쪽(❮), 우회전은 오른쪽(❯)을 가리킨다 —
    #     가로 줄의 가운데 줄(꼭짓점)이 위·아래 줄(양팔)보다 가리키는 쪽으로 쏠린다
    c4x, _ = centroid(f4)
    c5x, _ = centroid(f5)
    c6x, _ = centroid(f6)
    row_y = int(drive_top + (drive_bot - drive_top) * DRIVE_TURN_ROW_CENTER_FRAC)

    def point_diff(frame):
        mm = ar_mask(frame)
        mid = mm[row_y - 2:row_y + 3, 100:380]
        outer = np.vstack([mm[row_y - 16:row_y - 7, 100:380], mm[row_y + 7:row_y + 16, 100:380]])
        mx = np.where(mid)[1]
        ox = np.where(outer)[1]
        assert mx.size > 0 and ox.size > 0
        return float(mx.mean()) - float(ox.mean())

    diff5 = point_diff(f5)
    diff6 = point_diff(f6)
    assert diff5 < -8.0, f"⑤ 좌회전 가로 셰브론이 왼쪽(<<<<<)을 가리키지 않는다 ({diff5:.1f})"
    assert diff6 > 8.0, f"⑥ 우회전 가로 셰브론이 오른쪽(>>>>>)을 가리키지 않는다 ({diff6:.1f})"
    for idx, mode in ((4, "turn_left"), (5, "turn_right")):
        mm = ar_mask(items[idx][0])
        # 가로 줄(y 305~345)이 화면 양쪽으로 넓게 펼쳐지고, 가까운 쪽(큰 셰브론)이 그 방향 끝에 있다
        row_mask = mm[305:345]
        xs_row = np.where(row_mask)[1]
        assert int(xs_row.max() - xs_row.min()) > 170, f"frame {idx}: 가로 셰브론 줄 폭이 좁다"
        if mode == "turn_left":
            assert xs_row.max() > 315, f"frame {idx}: 좌회전 가까운 쪽(오른쪽) 셰브론이 없다 ({int(xs_row.max())})"
        else:
            assert xs_row.min() < 165, f"frame {idx}: 우회전 가까운 쪽(왼쪽) 셰브론이 없다 ({int(xs_row.min())})"
        # 가로 셰브론 줄과 레일 안 아이콘·거리 줄 사이에 빈 틈(겹침 0) — 레일 좌우 변(사선)은 제외한 안쪽
        gap = mm[346:358, 170:310]
        assert not gap.any(), f"frame {idx}: 가로 셰브론과 회전 아이콘·거리가 겹친다 (겹침 0 위반)"
        info_px = int(mm[360:388].sum())
        assert info_px > 300, f"frame {idx}: 레일 안 회전 아이콘·거리 화소 부족 ({info_px})"

    # ⑦ 차선변경 유도 화살표는 오른쪽에 + 레일 유지
    c7x, _ = centroid(f7)
    assert c7x > 240 + 10, f"⑦ 우측 차선변경 화살표가 오른쪽에 없다 ({c7x:.1f})"
    m7 = ar_mask(f7)
    rb7 = np.where(m7[410])[0]
    assert len(rb7) > 0 and int(rb7.max() - rb7.min()) > span_top + 30, "⑦ 차선변경에도 사다리꼴 레일이 있어야 한다"

    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (480 * len(items) + gap * (len(items) + 1), 640 + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (480 + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + 640 + 8), cap, fill=(170, 170, 170), font=font(10))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — 7 frames, walk band thickness near/far {near_cnt}/{far_cnt}px, pin zone px {pin_zone_px}, "
          f"rail span top/bottom {span_top}->{span_bottom}, turn point diffs L/R {diff5:.1f}/{diff6:.1f}, "
          f"lane-change x={c7x:.1f}, overlap gaps 0")


if __name__ == "__main__":
    main()
