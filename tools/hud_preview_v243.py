#!/usr/bin/env python3
"""
v4.3 안경 HUD 예상화면 렌더러 (480x640) — 7장면.

v4.2 렌더러의 하단 3분할 HUD·미니맵을 그대로 쓰고, v4.3 에서 바뀐 AR 을 얹는다:
  · 안경 자체 전방 카메라 차선 정렬 — LaneFitResult(소실점 높이·상/하단 반폭·중심 오프셋)를
    사다리꼴 레일의 상단 y(소실점 부근) · 상/하단 반폭 · 중심에 부드럽게 보간해 실제 차선 라인에 딱 맞춤
  · 스르륵 3.0초 주기(도보·차량) · 보간 τ 450ms(슬라이드 480ms) · 사인 Ease-In-Out 페이드 인·아웃
  · '필요할 때만 차량 AR 켜기' — 평상시 직진 구간 숨김(눈 피로 감소), 교차로 회전 250m 이내·
    차선변경·나들목/분기점/IC/JC 진입 때만 자동 ON (도보 AR 은 그대로)

장면:
  ① 차선 정렬 전 — 카메라 OFF(폴백): 기본 사다리꼴 레일이 실제 차선 라인과 어긋남
  ② 차선 정렬 후 — 안경 카메라 LaneFitResult 로 레일 상단 y·반폭·중심을 실제 차선에 정렬
  ③ 3.0초 Ease-In-Out — 정렬된 레일 안 5중 셰브론(맨 앞·맨 뒤가 작아지며 자연스럽게 등장·소멸)
  ④ 필요할 때만 AR — 직진 평상시: 차량 AR 숨김(레일·셰브론 없음)
  ⑤ 필요할 때만 AR — 교차로 좌회전 250m 이내: 자동 ON 가로 연속 셰브론 <<<<<
  ⑥ 필요할 때만 AR — 나들목/IC 진입: 자동 ON (레일 + 직진 셰브론)
  ⑦ 정렬 + 교차로 우회전 — 카메라 정렬 레일 + 가로 연속 셰브론 >>>>>

사용: python3 tools/hud_preview_v243.py screenshots/preview_glasses_v4_3.png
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

# HudRenderPolicy v4.3 상수와 같은 값 (640 기준)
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
AR_WALK_PULSE_PERIOD_MS = 3000
AR_DRIVE_PULSE_PERIOD_MS = 3000
AR_GREEN = (0, 255, 102)
UNDER_GREEN = (0, 136, 68)
LANE_DIM = (0, 58, 30)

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

# v4.3 카메라 차선 정렬 · Ease-In-Out
CAMERA_LANE_TOP_NOMINAL_HORIZON = 0.45
CAMERA_LANE_TOP_SHIFT_FRAC = 0.25
CAMERA_LANE_TOP_MAX_FRAC = 307.0 / 640.0
CAMERA_LANE_TOP_HALF_MIN_FRAC = 0.08
CAMERA_LANE_TOP_HALF_MAX_FRAC = 0.32
CAMERA_LANE_BOTTOM_HALF_MIN_FRAC = 0.10
CAMERA_LANE_BOTTOM_HALF_MAX_FRAC = 0.42
CAMERA_LANE_CENTER_SHIFT_FRAC = 0.22
CHEVRON_RAIL_MAX_RATIO = 0.86
CHEVRON_END_SIZE_SCALE = 0.55

_rot = v40._rot
_polyline = v40._polyline
_alpha_col = v40._alpha_col
_chevron_path_points = v40._chevron_path_points


def font(size, bold=False):
    return base.font(size, bold=bold)


def ease_in_out_sine(t):
    v = max(0.0, min(1.0, t))
    return 0.5 - 0.5 * math.cos(v * math.pi)


def ease_in_out_fade(t):
    v = max(0.0, min(1.0, t))
    tri = 1.0 - abs(2.0 * v - 1.0)
    return ease_in_out_sine(tri)


def chevron_alpha(phase, i, count=AR_CHEVRON_COUNT):
    t = (phase + i / float(count)) % 1.0
    return ease_in_out_fade(t)


def size_fade(flow_alpha):
    a = max(0.0, min(1.0, flow_alpha))
    return CHEVRON_END_SIZE_SCALE + (1.0 - CHEVRON_END_SIZE_SCALE) * a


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


def _walk_band(frame, cx, cy, yaw, half_w, y, depth, bend_x, thickness, alpha, brightness):
    """HudView.drawWalkChevronBand 재현 — 그림자 + 두꺼운 띠 채움 + 위·아래 이중 테두리."""
    draw = ImageDraw.Draw(frame)
    a = max(0.0, min(1.0, alpha))
    if a <= 0.01:
        return
    b = max(0.0, min(1.0, brightness))
    half = thickness * 0.5

    shadow_pts = _chevron_path_points(half_w, y, depth, bend_x, cx, cy, yaw)
    shadow_pts = [(px, py + thickness * 0.45 + depth * 0.12) for (px, py) in shadow_pts]
    _polyline(draw, shadow_pts, _alpha_col(a * (85.0 / 255.0), UNDER_GREEN), max(1, int(round(thickness * 0.9))))

    center_pts = _chevron_path_points(half_w, y, depth, bend_x, cx, cy, yaw)
    _polyline(draw, center_pts, _alpha_col(a * (150.0 / 255.0), AR_GREEN), max(1, int(round(thickness))))

    top_pts = _chevron_path_points(half_w, y - half, depth, bend_x, cx, cy, yaw)
    bottom_pts = _chevron_path_points(half_w, y + half, depth, bend_x, cx, cy, yaw)
    _polyline(draw, bottom_pts, _alpha_col(a * b * (190.0 / 255.0), AR_GREEN),
              max(1, int(round(max(1.1, thickness * 0.16)))))
    _polyline(draw, top_pts, _alpha_col(a * b, AR_GREEN),
              max(1, int(round(max(1.3, thickness * 0.24)))))


def draw_walk_ar(frame, rel_bearing_deg, phase, show_pin=False):
    """HudView.drawWalkArOverlay(v4.3: 3.0초 주기 · 사인 Ease-In-Out 페이드 인·아웃)."""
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
        t = (phase + i / float(AR_CHEVRON_COUNT)) % 1.0
        flow_alpha = ease_in_out_fade(t)
        sf = size_fade(flow_alpha)
        y = rh * (0.30 - t * 0.56)
        half_w = rw * (0.44 - t * 0.16)
        depth = rh * (0.17 - t * 0.08) * sf
        thickness = base_rh * (WALK_AR_BAND_NEAR_FRAC + (WALK_AR_BAND_FAR_FRAC - WALK_AR_BAND_NEAR_FRAC) * t) * sf
        alpha = (1.0 if straight else 0.86) * (0.22 + 0.78 * flow_alpha) * (1.0 - (1.0 - WALK_AR_FAR_ALPHA) * t)
        brightness = 1.0 if straight else 0.86
        _walk_band(frame, cx, cy, yaw, half_w, y, depth, half_w * 0.52 * bend, thickness, alpha, brightness)


def draw_walk_dest_pin(frame):
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    bw, base_top, base_bottom = _walk_base_geom(w, h)
    base_rh = base_bottom - base_top
    cx = w / 2.0
    cy = base_top + base_rh * WALK_AR_PIN_ZONE_FRAC * 0.66
    ring_r = max(8.0, min(16.0, min(bw * 0.075, base_rh * 0.105)))
    pin_r = ring_r * 0.5
    rx, ry = ring_r, ring_r * 0.55
    draw.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], outline=_alpha_col(1.0), width=2)
    draw.ellipse([cx - rx * 0.55, cy - ry * 0.55, cx + rx * 0.55, cy + ry * 0.55],
                 outline=_alpha_col(190.0 / 255.0), width=1)
    dot_r = max(1.8, ring_r * 0.14)
    draw.ellipse([cx - dot_r, cy - dot_r, cx + dot_r, cy + dot_r], fill=_alpha_col(1.0))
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


def default_geom(w, h, width_scale=1.0, center_offset=0.0):
    """카메라 정렬 없음(폴백): 기존 v4.2 기본 사다리꼴 레일."""
    bw = max(DRIVE_AR_MIN_WIDTH, min(DRIVE_AR_MAX_WIDTH, w * DRIVE_AR_WIDTH_FRAC))
    top = h * DRIVE_AR_TOP_FRAC
    bottom = h * DRIVE_AR_BOTTOM_FRAC
    rw = bw * width_scale
    cx = w / 2.0 + bw * DRIVE_AR_OFFSET_FRAC * max(-1.0, min(1.0, center_offset))
    return {
        "cx": cx,
        "top_y": top,
        "bottom_y": bottom,
        "top_half": rw * DRIVE_RAIL_TOP_HALF_FRAC,
        "bottom_half": rw * DRIVE_RAIL_BOTTOM_HALF_FRAC,
        "rw": rw,
        "base_bw": bw,
    }


def camera_geom(w, h, horizon=0.58, top_frac=0.10, bottom_frac=0.36, center_offset=-0.22):
    """안경 카메라 LaneFitResult → HudView v4.3 레일 기하(정책과 같은 식)."""
    bw = max(DRIVE_AR_MIN_WIDTH, min(DRIVE_AR_MAX_WIDTH, w * DRIVE_AR_WIDTH_FRAC))
    top = h * DRIVE_AR_TOP_FRAC
    bottom = h * DRIVE_AR_BOTTOM_FRAC
    rh = bottom - top
    shifted = top + (horizon - CAMERA_LANE_TOP_NOMINAL_HORIZON) * h * CAMERA_LANE_TOP_SHIFT_FRAC
    max_top = min(h * CAMERA_LANE_TOP_MAX_FRAC, bottom - rh * 0.55)
    top_y = max(top, min(max_top, shifted))
    top_half = max(w * CAMERA_LANE_TOP_HALF_MIN_FRAC, min(w * CAMERA_LANE_TOP_HALF_MAX_FRAC, w * top_frac))
    bottom_half = max(w * CAMERA_LANE_BOTTOM_HALF_MIN_FRAC, min(w * CAMERA_LANE_BOTTOM_HALF_MAX_FRAC, w * bottom_frac))
    top_half = min(top_half, bottom_half * 0.92)
    desired = w / 2.0 + center_offset * w * CAMERA_LANE_CENTER_SHIFT_FRAC
    cx = max(bottom_half + 2.0, min(w - bottom_half - 2.0, desired))
    return {
        "cx": cx,
        "top_y": top_y,
        "bottom_y": bottom,
        "top_half": top_half,
        "bottom_half": bottom_half,
        "rw": bottom_half / DRIVE_RAIL_BOTTOM_HALF_FRAC,
        "base_bw": bw,
    }


def draw_lane_lines(frame, geom, extend_top=0.0, extend_bottom=0.0):
    """실제 전방 차선 라인(은은한 초록) — 안경 카메라가 본 차선. 레일이 이 위에 딱 맞춰진다."""
    draw = ImageDraw.Draw(frame)
    cx, top_y, bottom_y = geom["cx"], geom["top_y"], geom["bottom_y"]
    th, bh = geom["top_half"], geom["bottom_half"]
    y0 = max(0.0, top_y - extend_top)
    y1 = min(frame.size[1] - 1.0, bottom_y + extend_bottom)
    for side in (-1.0, 1.0):
        # 레일 상/하단 반폭을 그대로 연장한 직선(차선 경계)
        t0 = (y0 - top_y) / max(1.0, bottom_y - top_y)
        t1 = (y1 - top_y) / max(1.0, bottom_y - top_y)
        x0 = cx + side * (th + (bh - th) * t0)
        x1 = cx + side * (th + (bh - th) * t1)
        draw.line([(x0, y0), (x1, y1)], fill=LANE_DIM, width=3)
        # 차선 흰 점선 느낌(밝은 점) — 은은하게
        for k in range(6):
            tt = 0.12 + k * 0.15
            yy = top_y + (bottom_y - top_y) * tt
            if yy > y1:
                continue
            xx = cx + side * (th + (bh - th) * tt)
            draw.ellipse([xx - 2, yy - 2, xx + 2, yy + 2], fill=(0, 60, 32))


def draw_drive_rail(frame, geom):
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    cx, top, bottom = geom["cx"], geom["top_y"], geom["bottom_y"]
    top_half, bottom_half = geom["top_half"], geom["bottom_half"]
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
    foot_col = _alpha_col(120.0 / 255.0)
    draw.line([(cx - bottom_half, bottom - 0.5), (cx - bottom_half * 0.72, bottom - 0.5)], fill=foot_col, width=1)
    draw.line([(cx + bottom_half * 0.72, bottom - 0.5), (cx + bottom_half, bottom - 0.5)], fill=foot_col, width=1)
    # 레일 위 중앙 점(소실점 방향) — 상단 y 가 실제 소실점 부근에 맞았음을 보여 준다
    cy = (top + bottom) / 2.0
    draw.line([(cx, top), (cx, top + 10)], fill=_alpha_col(120.0 / 255.0), width=1)
    draw.ellipse([cx - 2, cy - 2, cx + 2, cy + 2], fill=_alpha_col(140.0 / 255.0))


def _chevron_rail_half(geom, t):
    u = 0.80 - t * 0.56
    return geom["top_half"] + (geom["bottom_half"] - geom["top_half"]) * u


def draw_drive_straight(frame, phase, geom, width_scale=1.0):
    """HudView.drawDriveArOverlay(직진) — v4.3: 레일 안 5중 셰브론(Ease-In-Out 페이드·크기 곡선)."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    top, bottom = geom["top_y"], geom["bottom_y"]
    rh = bottom - top
    cy = (top + bottom) / 2.0
    cx = geom["cx"]
    rw, base_bw = geom["rw"], geom["base_bw"]
    base_bottom = max(DRIVE_AR_MIN_WIDTH, min(DRIVE_AR_MAX_WIDTH, w * DRIVE_AR_WIDTH_FRAC)) * DRIVE_RAIL_BOTTOM_HALF_FRAC
    ratio = max(0.5, min(2.4, geom["bottom_half"] / base_bottom))
    draw_drive_rail(frame, geom)
    for i in range(AR_CHEVRON_COUNT):
        t = (phase + i / float(AR_CHEVRON_COUNT)) % 1.0
        flow_alpha = ease_in_out_fade(t)
        sf = size_fade(flow_alpha)
        y = top + rh * (0.80 - t * 0.56) - cy
        base_half = rw * (0.44 - t * 0.16) * width_scale * ratio
        half_w = min(base_half, _chevron_rail_half(geom, t) * CHEVRON_RAIL_MAX_RATIO)
        depth = rh * (0.14 - t * 0.045) * sf
        stroke_w = (2.4 - t * 0.6) * sf
        alpha = 0.20 + 0.80 * flow_alpha
        pts = _chevron_path_points(half_w, y, depth, 0.0, cx, cy, 0.0)
        _polyline(draw, pts, _alpha_col(alpha), max(1, int(round(stroke_w))))


def draw_drive_turn(frame, mode, phase, geom, dist_text="80m", rel_bearing_deg=0.0):
    """HudView.drawDriveTurnChevrons + drawDriveTurnInfo — 가로 연속 셰브론 + 레일 안 회전 아이콘·거리."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    top, bottom = geom["top_y"], geom["bottom_y"]
    rh = bottom - top
    cx = geom["cx"]
    rw_scaled = geom["rw"]
    draw_drive_rail(frame, geom)

    sign = -1.0 if mode == "turn_left" else 1.0
    mag = abs(rel_bearing_deg)
    if not (mag >= 8.0):
        mag = 38.0
    mag = max(15.0, min(60.0, mag))
    yaw = sign * mag
    row_cy = h * DRIVE_AR_TOP_FRAC + (h * DRIVE_AR_BOTTOM_FRAC - h * DRIVE_AR_TOP_FRAC) * DRIVE_TURN_ROW_CENTER_FRAC
    info_cy = h * DRIVE_AR_TOP_FRAC + (h * DRIVE_AR_BOTTOM_FRAC - h * DRIVE_AR_TOP_FRAC) * DRIVE_TURN_INFO_CENTER_FRAC
    half_span = rw_scaled * DRIVE_TURN_ROW_HALF_FRAC
    tilt = yaw * 0.12

    for i in range(DRIVE_TURN_CHEVRON_COUNT):
        t = (phase + i / float(DRIVE_TURN_CHEVRON_COUNT)) % 1.0
        flow_alpha = ease_in_out_fade(t)
        sf = size_fade(flow_alpha)
        if mode == "turn_left":
            x = cx + half_span - 2.0 * half_span * t
            d = -1.0
        else:
            x = cx - half_span + 2.0 * half_span * t
            d = 1.0
        scale_s = (1.0 - (1.0 - DRIVE_TURN_CHEVRON_MIN_SCALE) * t) * sf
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


def draw_drive_lane_change(frame, side, geom, rel_bearing_deg=0.0, phase=0.5):
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    top, bottom = geom["top_y"], geom["bottom_y"]
    rh = bottom - top
    cy = (top + bottom) / 2.0
    rw_s = geom["rw"]
    cx = geom["cx"]
    draw_drive_rail(frame, geom)

    slide = side * DRIVE_AR_SLIDE_FRAC * geom["base_bw"]
    slide_pulse = slide + math.sin(phase * 2 * math.pi) * geom["base_bw"] * 0.02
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
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_glasses_v4_3.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    c = (37.4563, 126.7052)
    r_drive = [c, (c[0] + 0.0012, c[1]), (c[0] + 0.0024, c[1] + 0.0002), (c[0] + 0.0036, c[1] + 0.0002)]
    W, H = 480, 640
    g_base = default_geom(W, H)
    g_fit = camera_geom(W, H, horizon=0.58, top_frac=0.10, bottom_frac=0.36, center_offset=-0.22)
    top_px = int(H * DRIVE_AR_TOP_FRAC)
    bot_px = int(H * DRIVE_AR_BOTTOM_FRAC)

    # ① 차선 정렬 전 — 카메라 OFF(폴백): 기본 레일이 실제 차선과 어긋난다
    f1 = base.render_triple(
        W, H, c, r_drive, turn_point=r_drive[-1], speed=48, limit=60, over=False, eta_text="21:58",
        maneuver="straight", distance_text="320m", road_text="서곶로", icon="car",
    )
    draw_lane_lines(f1, g_fit)
    draw_drive_straight(f1, 0.10, g_base)

    # ② 차선 정렬 후 — 안경 카메라 LaneFitResult 로 레일을 실제 차선에 맞춤
    f2 = base.render_triple(
        W, H, c, r_drive, turn_point=r_drive[-1], speed=48, limit=60, over=False, eta_text="21:58",
        maneuver="straight", distance_text="320m", road_text="안경 카메라 차선 정렬", icon="car",
    )
    draw_lane_lines(f2, g_fit)
    draw_drive_straight(f2, 0.10, g_fit)

    # ③ 3.0초 Ease-In-Out — 정렬된 레일 안 5중 셰브론(맨 앞·맨 뒤가 작아지며 자연스럽게 등장·소멸)
    f3 = base.render_triple(
        W, H, c, r_drive, turn_point=r_drive[-1], speed=48, limit=60, over=False, eta_text="21:58",
        maneuver="straight", distance_text="320m", road_text="3.0초 스르륵 · Ease-In-Out", icon="car",
    )
    draw_lane_lines(f3, g_fit)
    draw_drive_straight(f3, 0.32, g_fit)

    # ④ 필요할 때만 AR — 직진 평상시: 차량 AR 숨김(레일·셰브론 없음)
    f4 = base.render_triple(
        W, H, c, r_drive, turn_point=r_drive[-1], speed=50, limit=60, over=False, eta_text="21:58",
        maneuver="straight", distance_text="800m", road_text="직진 평상시 · AR 숨김(눈 피로↓)", icon="car",
    )

    # ⑤ 필요할 때만 AR — 교차로 좌회전 250m 이내: 자동 ON (<<<<<)
    f5 = base.render_triple(
        W, H, c, r_drive, turn_point=r_drive[-1], speed=40, limit=50, over=False, eta_text="21:59",
        maneuver="left", distance_text="120m", road_text="좌회전 250m 이내 · AR 자동 ON", icon="car",
        lanes=("L", "L", "S", "-"),
    )
    draw_drive_turn(f5, "turn_left", 0.12, g_fit, dist_text="80m", rel_bearing_deg=-10.0)

    # ⑥ 필요할 때만 AR — 나들목/IC 진입: 자동 ON (레일 + 직진 셰브론)
    f6 = base.render_triple(
        W, H, c, r_drive, turn_point=r_drive[-1], speed=60, limit=80, over=False, eta_text="21:59",
        maneuver="straight", distance_text="300m", road_text="인천IC 진입 · AR 자동 ON", icon="car",
    )
    draw_drive_straight(f6, 0.50, g_base)

    # ⑦ 정렬 + 교차로 우회전 — 카메라 정렬 레일 + 가로 연속 셰브론 >>>>>
    f7 = base.render_triple(
        W, H, c, r_drive, turn_point=r_drive[-1], speed=42, limit=60, over=False, eta_text="21:58",
        maneuver="right", distance_text="80m", road_text="우회전 · 카메라 정렬 레일", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    draw_lane_lines(f7, g_fit)
    draw_drive_turn(f7, "turn_right", 0.42, g_fit, dist_text="120m", rel_bearing_deg=12.0)

    items = [
        (f1, "① 차선 정렬 전 — 카메라 OFF(폴백): 기본 레일이 실제 차선 라인과 어긋남"),
        (f2, "② 차선 정렬 후 — 안경 카메라: 소실점 0.58 · 상단 y 306 · 반폭 48→173px · 중심 −23px"),
        (f3, "③ 3.0초 Ease-In-Out — 정렬된 레일 안 5중 셰브론(맨 앞·맨 뒤 자연스러운 페이드)"),
        (f4, "④ 필요할 때만 AR — 직진 평상시: 차량 AR 숨김 (눈 피로 방지)"),
        (f5, "⑤ 필요할 때만 AR — 교차로 좌회전 250m 이내: 자동 ON · 가로 셰브론 <<<<< + ↰ 80m"),
        (f6, "⑥ 필요할 때만 AR — 나들목/IC 진입: 자동 ON · 정렬 레일 + 직진 셰브론"),
        (f7, "⑦ 정렬 + 교차로 우회전 — 카메라 정렬 레일 + 가로 셰브론 >>>>> + ↱ 120m"),
    ]

    # ── 화소 검증 ────────────────────────────────────────────────────────
    top_h = int(H * TOP_FRACTION)  # 426

    def ar_mask(frame):
        a = np.asarray(frame)[:top_h, :, :].astype(int)
        return (a[..., 1] >= 70) & (a[..., 0] <= 20) & (a[..., 2] >= 15) & (a[..., 2] <= 160)

    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[top_h:, :, :].max()) > 0, f"frame {idx}: 하단 1/3 이 비어 있다"
        m = ar_mask(frame)
        if idx == 3:
            # ④ 직진 평상시 — AR 숨김: AR 밴드에 밝은 AR 화소가 없어야 한다
            assert int(m.sum()) == 0, f"④ 필요할 때만 AR 직진 평상시에 AR 이 보인다 ({int(m.sum())} px)"
            continue
        ys, xs = np.where(m)
        assert len(ys) > 150, f"frame {idx}: AR 화소 부족 {len(ys)}"
        band = np.zeros((top_h, W), dtype=bool)
        band[top_px - 8:min(top_h, bot_px + 9), :] = True
        assert not m[~band].any(), f"frame {idx}: AR 밴드 밖({top_px}~{bot_px})에 화소가 있다"
        assert int(ys.max()) < top_h, f"frame {idx}: AR 이 3분할 띠를 넘었다"

    # ① vs ② 레일 폭·중심 — 카메라 정렬 후 실제 차선에 맞춰 넓어지고 왼쪽으로 이동
    def rail_span_bottom(frame):
        mm = ar_mask(frame)
        r = np.where(mm[bot_px - 3])[0]
        assert len(r) > 0, "레일 하단 화소 없음"
        return int(r.min()), int(r.max())

    l1, r1 = rail_span_bottom(f1)
    l2, r2 = rail_span_bottom(f2)
    span1, span2 = r1 - l1, r2 - l2
    assert span2 > span1 + 80, f"② 정렬 후 레일이 실제 차선 폭으로 넓어지지 않았다 ({span1} → {span2})"
    cx2 = (l2 + r2) / 2.0
    exp_cx = g_fit["cx"]
    assert abs(cx2 - exp_cx) < 4.0, f"② 레일 중심 {cx2:.1f} ≠ 기대 {exp_cx:.1f}"
    # 레일 좌우 끝이 차선 라인(은은한 초록) 위에 맞는다 — 레일 바로 바깥 열의 차선 색 확인
    a2 = np.asarray(f2).astype(int)
    for xe in (l2, r2):
        seg = a2[bot_px - 4:bot_px + 1, max(0, xe - 6):min(W, xe + 7)]
        lane_px = ((seg[..., 1] > 50) & (seg[..., 1] < 70) & (seg[..., 0] < 30) & (seg[..., 2] < 60)).sum()
        assert lane_px > 8, f"② 레일 끝({xe})이 차선 라인 위에 있지 않다 ({lane_px} px)"
    # 상단 y — 소실점(0.58) 반영으로 밴드 위(285)보다 아래
    row_top = np.where(ar_mask(f2)[top_px - 2:top_px + 40].any(axis=1))[0]
    top_y2 = top_px - 2 + int(row_top.min())
    assert 295 <= top_y2 <= 312, f"② 정렬 레일 상단 y {top_y2} 가 기대(306)와 다르다"
    # 기본(①)은 285 부근
    row_top1 = np.where(ar_mask(f1)[top_px - 2:top_px + 40].any(axis=1))[0]
    top_y1 = top_px - 2 + int(row_top1.min())
    assert 283 <= top_y1 <= 289, f"① 기본 레일 상단 y {top_y1}"

    # ③ Ease-In-Out 페이드: 위상 0.32 에서 5개 셰브론 알파·크기가 양 끝에서 작아진다
    phase3 = 0.32
    alphas = [chevron_alpha(phase3, i, AR_CHEVRON_COUNT) for i in range(AR_CHEVRON_COUNT)]
    sizes = [size_fade(a) for a in alphas]
    assert min(alphas) < 0.35 and max(alphas) > 0.85, f"③ 페이드 알파 편차 부족 {alphas}"
    assert min(sizes) < 0.72 and max(sizes) > 0.95, f"③ 크기 곡선 편차 부족 {sizes}"
    assert ease_in_out_fade(0.1) < math.sin(0.1 * math.pi) * 0.5, "③ 사인 ease-in-out 이 아니다"
    # ③ 중앙 세로줄 밝기 최대가 ②보다 부드럽게 퍼진다(화소 존재 확인)
    assert int(ar_mask(f3).sum()) > 150

    # ⑤⑦ 가로 연속 셰브론 방향 (v4.2 와 같은 검사)
    row_y = int(h_drive := H * DRIVE_AR_TOP_FRAC + (H * DRIVE_AR_BOTTOM_FRAC - H * DRIVE_AR_TOP_FRAC) * DRIVE_TURN_ROW_CENTER_FRAC)

    def point_diff(frame, geom):
        mm = ar_mask(frame)
        half_span = geom["rw"] * DRIVE_TURN_ROW_HALF_FRAC
        x0 = int(max(0, geom["cx"] - half_span - 4))
        x1 = int(min(W, geom["cx"] + half_span + 4))
        mid = mm[row_y - 2:row_y + 3, x0:x1]
        outer = np.vstack([mm[row_y - 16:row_y - 7, x0:x1], mm[row_y + 7:row_y + 16, x0:x1]])
        mx = np.where(mid)[1]
        ox = np.where(outer)[1]
        assert mx.size > 0 and ox.size > 0
        return float(mx.mean()) - float(ox.mean())

    diff5 = point_diff(f5, g_fit)
    diff7 = point_diff(f7, g_fit)
    assert diff5 < -5.0, f"⑤ 좌회전 가로 셰브론이 왼쪽(<<<<<)을 가리키지 않는다 ({diff5:.1f})"
    assert diff7 > 5.0, f"⑦ 우회전 가로 셰브론이 오른쪽(>>>>>)을 가리키지 않는다 ({diff7:.1f})"
    for idx in (4, 6):
        mm = ar_mask(items[idx][0])
        gx0 = int(g_fit["cx"] - 70)
        gx1 = int(g_fit["cx"] + 70)
        gap = mm[344:358, gx0:gx1]
        assert not gap.any(), f"frame {idx}: 가로 셰브론과 회전 아이콘·거리가 겹친다"
        info_px = int(mm[360:392].sum())
        assert info_px > 300, f"frame {idx}: 레일 안 회전 아이콘·거리 화소 부족 ({info_px})"

    # ⑥ 나들목/IC 장면 — 레일 + 직진 셰브론 존재
    assert int(ar_mask(f6).sum()) > 150

    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (W * len(items) + gap * (len(items) + 1), H + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (W + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + H + 8), cap, fill=(170, 170, 170), font=font(10))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — 7 frames, rail span bottom {span1}->{span2}px, center {cx2:.1f} (fit cx {exp_cx:.1f}), "
          f"top y before/after {top_y1}/{top_y2}, turn diffs L/R {diff5:.1f}/{diff7:.1f}, "
          f"ease alphas {[round(a, 2) for a in alphas]}, hidden-straight AR px 0, overlap gaps 0")


if __name__ == "__main__":
    main()
