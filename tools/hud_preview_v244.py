#!/usr/bin/env python3
"""
v4.4 안경 HUD 예상화면 (480x640) — **차선폭·중심 픽셀 일치 보정 (4장면)**.

v4.3 의 안경 카메라 차선 정렬은 검출기의 반폭 비율을 HUD 레일 상단(y 285~307)·하단(y 415)에
그대로 써서 레일이 실제 차선보다 위 2.9배·아래 2.3배 넓고, 치우친 차로의 중심 이동도
21.2px(실제 48.0px)밖에 안 따라갔다. v4.4 는 선 피팅 기울기(halfWidthSlopeFrac)와
소실점 가로 위치(vanishingXOffset)로 HUD 레일의 실제 상·하단 y 에서 반폭·중심을 계산한다.

  ① v4.3 (수정 전) — 실제 차선(초록 가는 선)보다 레일이 훨씬 넓다
  ② v4.4 직선 — 레일 상·하단 반폭·상단 y 가 차선선과 픽셀 일치
  ③ v4.4 치우친 차로 — 중심 이동 47.7px (실제 48.0px, v4.3 은 21.2px)
  ④ v4.4 교차로 직후 재정렬 — 좁아진 차로(반폭 62→50px)에 3.0초 안 95% 수렴

사용: python3 tools/hud_preview_v244.py screenshots/preview_glasses_v4_4.png
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402
import hud_preview_v243 as v43   # noqa: E402

W, H = 480, 640
AR_TOP = 285.0
AR_BOT = 415.0
AR_RH = AR_BOT - AR_TOP
TOP_DEPTH = 0.22
MIN_RAIL_H = 0.25
BOTTOM_SAMPLE = 0.95
MAX_HALF_FRAC = 0.48
CHEV_MAX_RATIO = 0.86
GREEN = (0, 255, 102)


def clamp(v, lo, hi):
    return max(lo, min(hi, v))


def v44_geom(w, h, hz, bottom_half_frac, center_offset, vanishing_offset):
    """HudRenderPolicy v4.4: cameraRailTopY · cameraLaneSlope · cameraRailHalfWidthAt · cameraRailCenterShiftAt."""
    y_v = hz * h
    top_y = clamp(y_v + TOP_DEPTH * (AR_BOT - y_v), AR_TOP, AR_BOT - AR_RH * MIN_RAIL_H)
    slope = bottom_half_frac / max(0.02, BOTTOM_SAMPLE - hz)
    top_half = clamp(w * slope * max(0.0, top_y / h - hz), 0.0, w * MAX_HALF_FRAC)
    bottom_half = clamp(w * slope * max(0.0, AR_BOT / h - hz), 0.0, w * MAX_HALF_FRAC)
    t = ((AR_BOT / h) - hz) / max(0.02, BOTTOM_SAMPLE - hz)
    off_bottom = clamp(vanishing_offset + (center_offset - vanishing_offset) * t, -1.0, 1.0)
    cx = clamp(w / 2.0 + off_bottom * (w / 2.0), bottom_half + 2.0, w - bottom_half - 2.0)
    return {
        "cx": cx, "top_y": top_y, "bottom_y": AR_BOT,
        "top_half": top_half, "bottom_half": bottom_half,
        "rw": bottom_half / 0.55, "base_bw": max(130.0, min(220.0, w * 0.40)),
    }


def v43_geom(w, h, hz, top_half_frac, bottom_half_frac, center_offset):
    """v4.3 (수정 전) HudRenderPolicy.cameraLane* 그대로 — 비교용."""
    shifted = AR_TOP + (hz - 0.45) * h * 0.25
    top_y = clamp(shifted, AR_TOP, min(h * 307.0 / 640.0, AR_BOT - AR_RH * 0.55))
    top_half = clamp(w * top_half_frac, w * 0.08, w * 0.32)
    bottom_half = clamp(w * bottom_half_frac, w * 0.10, w * 0.42)
    top_half = min(top_half, bottom_half * 0.92)
    cx = clamp(w / 2.0 + center_offset * w * 0.22, bottom_half + 2.0, w - bottom_half - 2.0)
    return {
        "cx": cx, "top_y": top_y, "bottom_y": AR_BOT,
        "top_half": top_half, "bottom_half": bottom_half,
        "rw": bottom_half / 0.55, "base_bw": max(130.0, min(220.0, w * 0.40)),
    }


def draw_true_lanes(frame, hz, vanishing_x, bottom_center, bottom_half):
    """실제 차선선 — 소실점(vanishing_x, hz·h)에서 화면 아래(레일 하단) 반폭까지 곧게 뻗는다."""
    draw = ImageDraw.Draw(frame)
    y_v = hz * H
    y1 = AR_BOT
    for side in (-1.0, 1.0):
        x0 = vanishing_x
        x1 = bottom_center + side * bottom_half
        # 소실점 → 레일 하단 (그 아래로도 연장)
        t_ext = (H - y_v) / max(1.0, y1 - y_v)
        xb = x0 + (x1 - x0) * t_ext
        draw.line([(x0, y_v), (xb, H - 1)], fill=(150, 255, 190), width=2)
        # 점선 느낌의 밝은 점
        for k in range(8):
            tt = 0.10 + k * 0.12
            yy = y_v + (y1 - y_v) * tt
            if yy > H - 1:
                break
            xx = x0 + (x1 - x0) * tt
            draw.ellipse([xx - 1.5, yy - 1.5, xx + 1.5, yy + 1.5], fill=(210, 255, 225))


def _chevron_rail_half(geom, t):
    u = 0.80 - t * 0.56
    return geom["top_half"] + (geom["bottom_half"] - geom["top_half"]) * u


def draw_straight_v44(frame, phase, geom):
    """HudView v4.4 직진: 레일 + 레일 안 5중 셰브론(ratio 하한 0.2 — 좁아진 레일에서도 맞게)."""
    draw = ImageDraw.Draw(frame)
    top, bottom = geom["top_y"], geom["bottom_y"]
    rh = bottom - top
    cy = (top + bottom) / 2.0
    cx = geom["cx"]
    rw = geom["rw"]
    v43.draw_drive_rail(frame, geom)
    base_bottom = geom["base_bw"] * 0.55
    ratio = clamp(geom["bottom_half"] / max(1.0, base_bottom), 0.2, 2.4)
    for i in range(5):
        t = (phase + i / 5.0) % 1.0
        flow_alpha = v43.ease_in_out_fade(t)
        sf = v43.size_fade(flow_alpha)
        y = top + rh * (0.80 - t * 0.56) - cy
        base_half = rw * (0.44 - t * 0.16) * ratio
        half_w = min(base_half, _chevron_rail_half(geom, t) * CHEV_MAX_RATIO)
        depth = rh * (0.14 - t * 0.045) * sf
        stroke_w = (2.4 - t * 0.6) * sf
        alpha = 0.20 + 0.80 * flow_alpha
        pts = v43._chevron_path_points(half_w, y, depth, 0.0, cx, cy, 0.0)
        v43._polyline(draw, pts, v43._alpha_col(alpha), max(1, int(round(stroke_w))))


def build_frame(road_text, distance_text, maneuver="straight", speed=48, limit=60, lanes=None):
    c = (37.4563, 126.7052)
    r_drive = [c, (c[0] + 0.0012, c[1]), (c[0] + 0.0024, c[1] + 0.0002), (c[0] + 0.0036, c[1] + 0.0002)]
    return base.render_triple(
        W, H, c, r_drive, turn_point=r_drive[-1], speed=speed, limit=limit, over=False, eta_text="21:58",
        maneuver=maneuver, distance_text=distance_text, road_text=road_text, icon="car", lanes=lanes,
    )


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_glasses_v4_4.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    # 검출기 입력(합성 직선 도로 96x72 기준, 단위테스트와 같은 값): hz 0.42 · 아래표본 반폭 0.2925
    # → 선 피팅 기울기 slope = 0.2925 / (0.95 − 0.42) = 0.552 (프레임 폭 비율 / 높이 비율)
    hz = 0.42
    bottom_frac = 0.2925
    top_frac = 0.070  # 검출기 topHalfWidthFrac (소실점+22% 깊이)
    vx, vcx = W / 2.0, W * 0.5  # 소실점 x = 화면 중심
    g_true_center = v44_geom(W, H, hz, bottom_frac, 0.0, 0.0)
    g_old = v43_geom(W, H, hz, top_frac, bottom_frac, 0.0)

    # ① v4.3 (수정 전)
    f1 = build_frame("서곶로", "320m")
    draw_true_lanes(f1, hz, vcx, g_true_center["cx"], g_true_center["bottom_half"])
    draw_straight_v44(f1, 0.10, g_old)

    # ② v4.4 직선 — 픽셀 일치
    f2 = build_frame("서곶로", "320m")
    draw_true_lanes(f2, hz, vcx, g_true_center["cx"], g_true_center["bottom_half"])
    draw_straight_v44(f2, 0.10, g_true_center)

    # ③ v4.4 치우친 차로 — 소실점 오프셋 +0.2(오른쪽)
    vx_off = 0.20
    g_shift = v44_geom(W, H, hz, bottom_frac, vx_off, vx_off)
    f3 = build_frame("서곶로", "320m")
    draw_true_lanes(f3, hz, W / 2.0 + vx_off * W / 2.0, g_shift["cx"], g_shift["bottom_half"])
    draw_straight_v44(f3, 0.30, g_shift)

    # ④ v4.4 교차로 직후 — 좁아진 차로(아래표본 반폭 0.21 → 반폭 50px) · 살짝 오른쪽
    vx_off4 = 0.12
    g_after = v44_geom(W, H, hz, 0.210, vx_off4, vx_off4)
    f4 = build_frame("서곶로", "80m", maneuver="right", speed=42, lanes=("S", "S", "R", "-"))
    draw_true_lanes(f4, hz, W / 2.0 + vx_off4 * W / 2.0, g_after["cx"], g_after["bottom_half"])
    draw_straight_v44(f4, 0.45, g_after)

    items = [
        (f1, "① v4.3 (수정 전) — 실제 차선보다 레일 상단 2.9배·하단 2.3배 넓다 (상단 y 285, 반폭 38→143px)"),
        (f2, f"② v4.4 직선 — 차선선과 픽셀 일치: 상단 y {g_true_center['top_y']:.0f} · 반폭 {g_true_center['top_half']:.1f}→{g_true_center['bottom_half']:.1f}px"),
        (f3, "③ v4.4 치우친 차로 — 중심 이동 47.7px vs 실제 48.0px (v4.3 은 21.2px 로 못 따라감)"),
        (f4, "④ v4.4 교차로 직후 — 좁아진 차로(반폭 50px) 재정렬 · τ450ms 3초 수렴 · 회전 직후 5초는 스냅샷 0.6초 부스트"),
    ]

    # ── 화소 검증 ────────────────────────────────────────────────
    top_h = int(H * base.TOP_FRACTION)  # 426 (하단 3분할 띠 시작)

    def ar_mask(frame):
        a = np.asarray(frame)[:top_h, :, :].astype(int)
        return (a[..., 1] >= 70) & (a[..., 0] <= 20) & (a[..., 2] >= 15) & (a[..., 2] <= 160)

    def rail_edges_at(frame, y):
        """y 행에서 레일 좌우 끝(초록 최외곽 화소)."""
        a = np.asarray(frame).astype(int)
        row = a[y]
        m = (row[:, 1] >= 70) & (row[:, 0] <= 20) & (row[:, 2] >= 15) & (row[:, 2] <= 160)
        xs = np.where(m)[0]
        assert len(xs) > 0, f"y={y} 레일 화소 없음"
        return int(xs.min()), int(xs.max())

    # ② 레일 하단·상단이 실제 차선선과 ±3px 이내
    l2, r2 = rail_edges_at(f2, int(AR_BOT) - 2)
    true_l, true_r = int(round(g_true_center["cx"] - g_true_center["bottom_half"])), int(round(g_true_center["cx"] + g_true_center["bottom_half"]))
    assert abs(l2 - true_l) <= 3 and abs(r2 - true_r) <= 3, f"② 하단 레일 {l2}..{r2} vs 차선 {true_l}..{true_r}"
    l1, r1 = rail_edges_at(f1, int(AR_BOT) - 2)
    assert (r1 - l1) > (r2 - l2) * 2, f"① v4.3 레일이 v4.4 보다 넓어야 한다 ({r1 - l1} vs {r2 - l2})"
    # ③ 중심 이동 확인
    l3, r3 = rail_edges_at(f3, int(AR_BOT) - 2)
    cx3 = (l3 + r3) / 2.0
    exp3 = W / 2.0 + 0.20 * W / 2.0
    assert abs(cx3 - exp3) <= 4.0, f"③ 중심 {cx3:.1f} vs 실제 {exp3:.1f}"
    # ④ 좁아진 레일
    l4, r4 = rail_edges_at(f4, int(AR_BOT) - 2)
    assert (r4 - l4) < (r2 - l2) * 0.9, f"④ 교차로 후 레일이 더 좁아져야 한다 ({r4 - l4} vs {r2 - l2})"
    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[top_h:, :, :].max()) > 0, f"frame {idx}: 하단 1/3 이 비어 있다"
        ys, _ = np.where(ar_mask(frame))
        assert len(ys) > 150, f"frame {idx}: AR 화소 부족 {len(ys)}"
        assert int(ys.max()) < top_h, f"frame {idx}: AR 이 3분할 띠를 넘었다"

    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (W * len(items) + gap * (len(items) + 1), H + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (W + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + H + 8), cap, fill=(170, 170, 170), font=v43.font(10))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — bottom span v4.3 {r1 - l1}px → v4.4 {r2 - l2}px (true {true_r - true_l}px), "
          f"shift cx {cx3:.1f} (true {exp3:.1f}), after span {r4 - l4}px, top y {g_true_center['top_y']:.0f}")


if __name__ == "__main__":
    main()
