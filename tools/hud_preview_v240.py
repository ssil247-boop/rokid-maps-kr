#!/usr/bin/env python3
"""
v4.0 안경 HUD 예상화면 렌더러 (480x640) — 6장면.

v3.9 렌더러(`hud_preview_v239.py`)의 하단 3분할 HUD·미니맵을 그대로 쓰고,
v4.0 에서 바뀐 중앙 AR(스무스 3중 셰브론 펄스 · 코너 카메라 보정 · 차량 직진/차선변경 · 대중교통 범위)을 얹는다:
  ① 도보 스무스 AR — 앞으로 흐르는 3중 셰브론 펄스(정면, 1.5초 주기, 16ms당 ~0.06 스르륵)
  ② 도보 코너 카메라 보정 AR — 우회전 상대각 35° + 카메라 소실점 보정 +10° = 45°, 셰브론 휘어짐
  ③ 차량 직진 AR — 얇은 #00FF66 원근 3중 셰브론이 앞으로 흐름(차량 중앙 AR 스위치 ON)
  ④ 차량 차선변경 AR — 우측 차로로 스르륵 미끄러지며 기울어지는 얇은 윤곽선 유도 화살표(+18°)
  ⑤ 차량 차선변경 AR — 좌측(-18°) 유도 화살표
  ⑥ 대중교통 버스 탑승 — 중앙 AR 없음(기존 하단 3분할 정류장 안내만) — 대중교통 승차 시 AR OFF 확인

사용: python3 tools/hud_preview_v240.py screenshots/preview_glasses_v4_0.png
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
TOP_FRACTION = base.TOP_FRACTION

# HudRenderPolicy v4.0 상수와 같은 값 (640 기준)
AR_TOP_FRAC = 180.0 / 640.0
AR_BOTTOM_FRAC = 330.0 / 640.0
WALK_AR_MAX_YAW_DEG = 60.0
AR_GREEN = (0, 255, 102)      # #00FF66
UNDER_GREEN = (0, 136, 68)
DRIVE_AR_SLIDE_FRAC = 0.30
DRIVE_AR_TILT_DEG = 18.0


def font(size, bold=False):
    return base.font(size, bold=bold)


def _rot(px, py, cx, cy, deg):
    rad = math.radians(deg)
    dx, dy = px - cx, py - cy
    return (cx + dx * math.cos(rad) - dy * math.sin(rad),
            cy + dx * math.sin(rad) + dy * math.cos(rad))


def _quad_points(p0, p1, p2, n=14):
    pts = []
    for i in range(n + 1):
        t = i / n
        x = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t ** 2 * p2[0]
        y = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t ** 2 * p2[1]
        pts.append((x, y))
    return pts


def _alpha_col(alpha, col=AR_GREEN):
    return tuple(max(0, min(255, int(round(c * alpha)))) for c in col)


def _chevron_path_points(half_w, y, depth, bend_x, cx, cy, yaw):
    """HudView.arChevronPath 와 같은 2차 베지어 셰브론 — tip 이 bendX 만큼 휘어진다."""
    tip_y = y - depth * 1.6
    ctrl_l = ((-half_w + bend_x) / 2.0, (y + tip_y) / 2.0 + depth * 0.12)
    ctrl_r = ((half_w + bend_x) / 2.0, (y + tip_y) / 2.0 + depth * 0.12)
    left = _quad_points((-half_w, y), ctrl_l, (bend_x, tip_y), 10)
    right = _quad_points((bend_x, tip_y), ctrl_r, (half_w, y), 10)
    pts = left + right[1:]
    return [_rot(cx + px, cy + py, cx, cy, yaw) for (px, py) in pts]


def _polyline(draw, pts, col, width):
    for i in range(len(pts) - 1):
        draw.line([pts[i], pts[i + 1]], fill=col, width=width)
        r = width / 2.0
        px, py = pts[i + 1]
        draw.ellipse([px - r, py - r, px + r, py + r], fill=col)


def draw_walk_ar(frame, rel_bearing_deg, phase, stroke_scale=1.0):
    """HudView.drawWalkArOverlay(v4.0 스무스 3중 셰브론 펄스) 재현."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    bw = max(120.0, min(220.0, w * 0.42))
    cx = w / 2.0
    cy = h * (AR_TOP_FRAC + AR_BOTTOM_FRAC) / 2.0
    rw = bw
    rh = h * (AR_BOTTOM_FRAC - AR_TOP_FRAC)
    yaw_target = max(-WALK_AR_MAX_YAW_DEG, min(WALK_AR_MAX_YAW_DEG, rel_bearing_deg))
    straight = abs(rel_bearing_deg) <= 15.0
    yaw = yaw_target * 0.65
    bend = max(-1.0, min(1.0, yaw_target / WALK_AR_MAX_YAW_DEG))
    for i in range(3):
        t = ((phase + i / 3.0) % 1.0)
        flow_alpha = max(0.0, math.sin(t * math.pi))
        y = rh * (0.30 - t * 0.56)
        half_w = rw * (0.44 - t * 0.16)
        depth = rh * (0.15 - t * 0.05)
        stroke_w = (3.4 - t * 0.4) if straight else (2.4 - t * 0.4)
        alpha = (1.0 if straight else 0.86) * (0.22 + 0.78 * flow_alpha)
        col = _alpha_col(alpha)
        pts = _chevron_path_points(half_w, y, depth, half_w * 0.52 * bend, cx, cy, yaw)
        _polyline(draw, pts, col, max(1, int(round(stroke_w * stroke_scale))))
        # 눕힌 바닥면 테두리
        under_pts = _chevron_path_points(half_w, y + depth * 0.38, depth * 0.78, half_w * 0.52 * bend, cx, cy, yaw)
        _polyline(draw, under_pts, _alpha_col(alpha * 0.47, UNDER_GREEN), 1)


def draw_drive_straight_ar(frame, phase):
    """HudView.drawDriveArOverlay(직진) — 얇은 #00FF66 원근 3중 셰브론이 앞으로 흐름."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    bw = max(160.0, min(260.0, w * 0.50))
    cx = w / 2.0
    cy = h * (AR_TOP_FRAC + AR_BOTTOM_FRAC) / 2.0
    rw = bw
    rh = h * (AR_BOTTOM_FRAC - AR_TOP_FRAC)
    for i in range(3):
        t = ((phase + i / 3.0) % 1.0)
        flow_alpha = max(0.0, math.sin(t * math.pi))
        y = rh * (0.30 - t * 0.56)
        half_w = rw * (0.44 - t * 0.16)
        depth = rh * (0.14 - t * 0.045)
        stroke_w = 2.4 - t * 0.6
        alpha = 0.20 + 0.80 * flow_alpha
        pts = _chevron_path_points(half_w, y, depth, 0.0, cx, cy, 0.0)
        _polyline(draw, pts, _alpha_col(alpha), max(1, int(round(stroke_w))))


def draw_drive_lane_change_ar(frame, side, rel_bearing_deg=0.0, phase=0.5):
    """HudView.drawDriveLaneChangeArrow — 목표 차로 쪽으로 미끄러지며 기울어지는 얇은 윤곽선 화살표."""
    w, h = frame.size
    draw = ImageDraw.Draw(frame)
    bw = max(160.0, min(260.0, w * 0.50))
    cx = w / 2.0
    cy = h * (AR_TOP_FRAC + AR_BOTTOM_FRAC) / 2.0
    rw = bw
    rh = h * (AR_BOTTOM_FRAC - AR_TOP_FRAC)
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
    # HudView 와 같은 화살표 꼴(테두리만)
    shaft_half = rw * 0.085
    shaft_bottom = rh * 0.40
    neck_y = -rh * 0.22
    tip_y = -rh * 0.46
    head_half = rw * 0.20
    local = [
        (0.0, tip_y), (head_half, neck_y), (shaft_half, neck_y), (shaft_half, shaft_bottom),
        (-shaft_half, shaft_bottom), (-shaft_half, neck_y), (-head_half, neck_y), (0.0, tip_y),
    ]
    pts = []
    for (px, py) in local:
        yy = py - rh * 0.30  # pivot 보정 후 다시 더함
        rot = _rot(ax + px, pivot_y + yy, ax, pivot_y, tilt)
        pts.append(rot)
    _polyline(draw, pts, col, 2)
    # 가운데 흐르는 점선
    cl0 = _rot(ax, pivot_y + (shaft_bottom - rh * 0.04 - rh * 0.30), ax, pivot_y, tilt)
    cl1 = _rot(ax, pivot_y + (neck_y - rh * 0.30), ax, pivot_y, tilt)
    steps = 6
    for k in range(0, steps, 2):
        p0 = (cl0[0] + (cl1[0] - cl0[0]) * k / steps, cl0[1] + (cl1[1] - cl0[1]) * k / steps)
        p1 = (cl0[0] + (cl1[0] - cl0[0]) * (k + 1) / steps, cl0[1] + (cl1[1] - cl0[1]) * (k + 1) / steps)
        draw.line([p0, p1], fill=inner_col, width=1)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_glasses_v4_0.png"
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

    # ① 도보 스무스 AR — 직진, 펄스 위상 0.30 (셰브론 3개가 서로 다른 위치에서 흐름)
    f1 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="straight", distance_text="80m",
        road_text="수산물회센타까지 80m", icon="walk",
    )
    v38.repaint_mini(f1, 480, 640, c, r_walk, walking=True)
    draw_walk_ar(f1, 0.0, 0.30)

    # ② 도보 코너 카메라 보정 AR — 우회전 상대각 35° + 카메라 보정 +10° = 45°
    f2 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:55",
        maneuver="right", distance_text="우회전",
        road_text="수산물회센타까지 65m", icon="walk",
    )
    v38.repaint_mini(f2, 480, 640, c, r_walk, walking=True)
    draw_walk_ar(f2, 45.0, 0.55)

    # ③ 차량 직진 AR — 얇은 #00FF66 3중 셰브론 흐름
    f3 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=48, limit=60, over=False, eta_text="21:58",
        maneuver="straight", distance_text="320m",
        road_text="서곶로", icon="car",
    )
    draw_drive_straight_ar(f3, 0.28)

    # ④ 차량 차선변경 AR — 우측 (차선변경 유도 화살표가 오른쪽으로 미끄러지고 +18° 기울어짐)
    f4 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=42, limit=60, over=False, eta_text="21:58",
        maneuver="right", distance_text="80m",
        road_text="우회전 · 2차로", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    draw_drive_lane_change_ar(f4, +1, rel_bearing_deg=12.0)

    # ⑤ 차량 차선변경 AR — 좌측 (왼쪽으로 미끄러지고 -18° 기울어짐)
    f5 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=38, limit=50, over=False, eta_text="21:59",
        maneuver="left", distance_text="120m",
        road_text="좌회전 · 1차로", icon="car",
        lanes=("L", "L", "S", "-"),
    )
    draw_drive_lane_change_ar(f5, -1, rel_bearing_deg=-10.0, phase=0.7)

    # ⑥ 대중교통 버스 탑승 — 중앙 AR OFF (기존 하단 3분할 정류장·실시간 안내만)
    f6 = base.render_triple(
        480, 640, c, r_drive, turn_point=r_drive[-1],
        speed=22, limit=50, over=False, eta_text="21:57",
        maneuver="straight", distance_text="3정거장",
        road_text="다음 정류장 시청앞", icon="bus",
        arrival_text="72번 · 3분 후 도착",
    )

    items = [
        (f1, "① 도보 스무스 AR — 앞으로 흐르는 3중 셰브론 펄스(1.5초 주기, 정면 강조)"),
        (f2, "② 도보 코너 카메라 보정 AR — 우회전 35° + 소실점 보정 +10° = 45°, 셰브론 휘어짐"),
        (f3, "③ 차량 직진 AR — 얇은 #00FF66 원근 3중 셰브론이 앞으로 흐름"),
        (f4, "④ 차량 차선변경 AR(우측) — 목표 차로로 스르륵 미끄러지며 +18° 기울어진 유도 화살표"),
        (f5, "⑤ 차량 차선변경 AR(좌측) — 왼쪽 차로로 미끄러지는 유도 화살표(-18°)"),
        (f6, "⑥ 대중교통 버스 탑승 — 중앙 AR OFF · 하단 3분할 정류장·실시간 안내만 유지"),
    ]

    # ── 화소 검증 ────────────────────────────────────────────────────────
    w, h = 480, 640
    top_h = int(h * TOP_FRACTION)
    ar_top, ar_bot = int(h * AR_TOP_FRAC) - 60, int(h * AR_BOTTOM_FRAC) + 60
    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[top_h:, :, :].max()) > 0, f"frame {idx}: 하단 1/3 이 비어 있다"
        band = a[:top_h, :, :]
        mask = np.ones((top_h, w), dtype=bool)
        mask[max(0, ar_top):min(h, ar_bot), :] = False
        assert int(band[mask].max()) == 0, f"frame {idx}: 허용 영역 밖 상단 2/3 에 화소가 있다"

    def ar_mask(frame):
        a = np.asarray(frame)[max(0, ar_top):min(h, ar_bot), :, :]
        return (a[..., 1] >= 90) & (a[..., 0] <= 20) & (a[..., 2] >= 30)

    for idx in (0, 1, 2, 3, 4):
        m = ar_mask(items[idx][0])
        assert int(m.sum()) > 150, f"frame {idx}: AR 화소 부족 {int(m.sum())}"
    # ⑥ 버스 탑승 화면에는 중앙 AR 화소가 없어야 한다
    assert int(ar_mask(f6).sum()) == 0, "⑥ 버스 탑승 중에는 중앙 AR 이 없어야 한다"

    def centroid(frame):
        a = np.asarray(frame)[max(0, ar_top):min(h, ar_bot), :, :]
        m = (a[..., 1] >= 90) & (a[..., 0] <= 20) & (a[..., 2] >= 30)
        ys, xs = np.where(m)
        return float(xs.mean()), float(ys.mean()), xs, ys

    c1x, _, xs1, _ = centroid(f1)
    c2x, _, xs2, ys2 = centroid(f2)
    assert c2x > c1x + 8, f"② AR 화살표가 오른쪽으로 회전하지 않음 ({c2x:.1f} vs {c1x:.1f})"
    def lower_cx(frame):
        a = np.asarray(frame)[max(0, ar_top):min(h, ar_bot), :, :]
        m = (a[..., 1] >= 90) & (a[..., 0] <= 20) & (a[..., 2] >= 30)
        yy, xx = np.where(m)
        mid = (min(h, ar_bot) - max(0, ar_top)) / 2.0
        return float(xx[yy > mid].mean())
    assert lower_cx(f2) > lower_cx(f1) + 12, f"② AR 화살표가 오른쪽으로 기울지 않음 ({lower_cx(f2):.1f} vs {lower_cx(f1):.1f})"
    assert max(ys2) + max(0, ar_top) < top_h, "② AR 이 3분할 띠를 넘었다"
    # ④ 우측은 오른쪽, ⑤ 좌측은 왼쪽에 무게중심
    c4x, _, xs4, _ = centroid(f4)
    c5x, _, xs5, _ = centroid(f5)
    assert c4x > 240 + 15, f"④ 우측 유도 화살표가 오른쪽에 없다 ({c4x:.1f})"
    assert c5x < 240 - 15, f"⑤ 좌측 유도 화살표가 왼쪽에 없다 ({c5x:.1f})"
    assert c4x - c5x > 60, f"좌우 차선변경 화살표 위치 차이가 부족 ({c4x:.1f} vs {c5x:.1f})"
    # ② 는 ① 보다 화살표 무게중심이 오른쪽(회전·휘어짐)
    assert c2x > 240 + 5, f"② 보정 AR 이 오른쪽으로 기울지 않음 ({c2x:.1f})"
    # 미니맵·하단 3분할 유지(회귀)
    for idx in (0, 2, 5):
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
    print(f"pixel check OK — 6 frames, AR centroid straight={c1x:.1f} right45={c2x:.1f} laneR={c4x:.1f} laneL={c5x:.1f}, "
          f"bus AR pixels=0, top 2/3 clear outside AR band")


if __name__ == "__main__":
    main()
