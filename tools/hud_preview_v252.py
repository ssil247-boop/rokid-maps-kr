#!/usr/bin/env python3
"""
v5.2 안경 HUD 예상화면 (480x640) — **배터리 % · 공사중 그림 아이콘 · 직진 차선 오강조 수정 · TOD 추정 배지 · 방향 통일**.

  ① 직진 안내 — 겸용 4차선(SR)도 직진 안내에서는 `S` 만(우회전 화살표 굵게 표시 없음) · `[▲ 진행 12s]` 서울 실시간 · `84%`
  ② 좌회전 안내 — 좌회전 차선만 굵게 · `[■ 정지 25s]` · 3분할 중앙 아이콘·AR 이 좌회전 기준
  ③ 공사중 알림 — 상단 가운데 `공사중 120m` 칩 + 단색 녹색 `#00FF66` 공사 그림(배리케이드 + 콘) · `[⏱ 18s·추정]` 인천 TOD
  ④ 음성 제보 대기 — 안경테 1회 터치 직후 `음성 제보 대기 중...` · 배터리 미수신 `--%`

모든 새 요소는 단색 녹색 #00FF66 (알파·굵기·패턴으로만 위계).

사용: python3 tools/hud_preview_v252.py screenshots/preview_glasses_v5_2.png
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402
import hud_preview_v243 as v43    # noqa: E402
import hud_preview_v244 as v44    # noqa: E402
import hud_preview_v246 as v46    # noqa: E402
import hud_preview_v250 as v50    # noqa: E402

W, H = 480, 640
GREEN = (0, 255, 102)
TOP_H = int(H * base.TOP_FRACTION)
RIGHT_X0 = int(round(W * (1.0 - base.RIGHT_FRACTION)))
CENTER_X0 = int(round(W * base.LEFT_FRACTION))
CENTER_X1 = RIGHT_X0
BAND_BOTTOM = H - base.STATUS_LINE_H
STATUS_Y0 = H - base.STATUS_LINE_H


def emphasized_cell(code, maneuver):
    """LaneGuidePolicy.emphasizedCell 과 같은 규칙(v5.2 #12)."""
    norm = "".join(ch for ch in "SLRU" if ch in (code or "").upper())
    if not norm:
        return "-"
    if maneuver == "left":
        return norm if "L" in norm else "-"
    if maneuver == "right":
        return norm if "R" in norm else "-"
    if maneuver == "uturn":
        return norm if "U" in norm else "-"
    return "S" if "S" in norm else "-"


def draw_lanes_v52(frame, lanes, maneuver):
    """가운데 구역 차선 줄 — v5.2 강조 규칙으로 직접 그린다."""
    d = ImageDraw.Draw(frame)
    cells = [emphasized_cell(c, maneuver) for c in lanes]
    cz = (CENTER_X0, TOP_H, CENTER_X1, BAND_BOTTOM)
    cx = (cz[0] + cz[2]) / 2.0
    # 라벨
    if maneuver == "straight":
        if all(c == "S" for c in cells if c != "-"):
            label = "모든 차로 직진" if "-" not in cells else "직진 가능 차로"
        else:
            label = ""
    elif maneuver == "left":
        label = "왼쪽 1개 차로" if cells.count("L") == 1 and sum(1 for c in cells if "L" in c) == 1 else ""
    else:
        label = ""
    if label:
        d.text((cx, TOP_H + base.LANE_LABEL_TOP + base.LANE_LABEL_H / 2), label, fill=GREEN,
               font=base.font(base.LANE_LABEL_TEXT_SIZE, bold=True), anchor="mm")
    n = len(cells)
    row_w = n * base.LANE_CELL_W
    left = cx - row_w / 2
    top = TOP_H + base.LANE_TOP
    bottom = top + base.LANE_ROW_H
    for i, emph in enumerate(cells):
        ccx = left + i * base.LANE_CELL_W + base.LANE_CELL_W / 2
        ccy = top + base.LANE_ROW_H / 2
        active = emph != "-"
        base.draw_lane_arrow(d, ccx, ccy, emph if active else "S",
                             base.LANE_ON if active else base.LANE_OFF,
                             base.LANE_ACTIVE_STROKE if active else base.LANE_INACTIVE_STROKE)
    # 권장 차선 밑줄 (이어진 구간 하나로)
    rec = [i for i, e in enumerate(cells) if e != "-"]
    if rec:
        runs = []
        start = rec[0]
        prev = rec[0]
        for i in rec[1:]:
            if i == prev + 1:
                prev = i
            else:
                runs.append((start, prev))
                start = i
                prev = i
        runs.append((start, prev))
        bar_bot = bottom - base.LANE_UNDERLINE_GAP
        bar_top = bar_bot - base.LANE_UNDERLINE_H
        for a, b in runs:
            x0 = left + a * base.LANE_CELL_W + base.LANE_UNDERLINE_INSET
            x1 = left + (b + 1) * base.LANE_CELL_W - base.LANE_UNDERLINE_INSET
            d.rounded_rectangle([x0, bar_top, x1, bar_bot], radius=1.5, fill=base.LANE_ON)


def draw_battery(frame, pct=None):
    """상단 오른쪽 배터리 잔량 — 벡터 배터리 + `84%` / 미수신 `--%`."""
    d = ImageDraw.Draw(frame)
    x1 = W - 10
    y0 = 10
    bw, bh = 22, 11
    x0 = x1 - bw
    d.rounded_rectangle([x0, y0, x1, y0 + bh], radius=2, outline=GREEN, width=2)
    d.rectangle([x1 + 1, y0 + 3, x1 + 3, y0 + bh - 3], fill=GREEN)
    if pct is not None:
        fill_w = int((bw - 6) * max(0, min(100, pct)) / 100.0)
        if fill_w > 0:
            d.rectangle([x0 + 2, y0 + 2, x0 + 2 + fill_w, y0 + bh - 2], fill=GREEN)
        label = f"{pct}%"
    else:
        label = "--%"
    d.text((x0 - 4, y0 + bh / 2), label, fill=GREEN, font=base.font(11, bold=True), anchor="rm")
    # 상태줄에도 같은 값
    d.text((W - 6, STATUS_Y0 + base.STATUS_LINE_H / 2), label, fill=GREEN,
           font=base.font(8, bold=True), anchor="rm")


def draw_construction_icon(d, cx, cy, s=13.0):
    """단색 녹색 공사 그림 — 배리케이드(비껴 칠한 막대 2개) + 라바콘."""
    # 배리케이드: 가로 막대 2개 + 대각선 줄무늬
    for i, dy in enumerate((-7, 0)):
        y = cy + dy * s / 13.0
        d.rectangle([cx - s, y - 2, cx + s, y + 2], outline=GREEN, width=2)
        for k in range(-2, 3):
            xk = cx + k * s * 0.48
            d.line([(xk - 3, y + 2), (xk + 3, y - 2)], fill=GREEN, width=2)
    # 지지 다리
    d.line([(cx - s * 0.7, cy + 2), (cx - s * 0.85, cy + s * 0.9)], fill=GREEN, width=2)
    d.line([(cx + s * 0.7, cy + 2), (cx + s * 0.85, cy + s * 0.9)], fill=GREEN, width=2)
    # 라바콘 (오른쪽 아래)
    kx, kb = cx + s * 0.15, cy + s * 1.05
    d.polygon([(kx, kb - s * 1.0), (kx - s * 0.42, kb), (kx + s * 0.42, kb)], outline=GREEN, width=2)
    d.line([(kx - s * 0.25, kb - s * 0.42), (kx + s * 0.25, kb - s * 0.42)], fill=GREEN, width=2)
    d.rectangle([kx - s * 0.55, kb, kx + s * 0.55, kb + 2], fill=GREEN)


def draw_road_alert_chip(frame, text, with_icon=True):
    """상단 2/3 빈 영역 맨 위 가운데 — 공사중 그림 + `공사중 120m`."""
    d = ImageDraw.Draw(frame, "RGBA")
    f = base.font(12, bold=True)
    tw = d.textlength(text, font=f)
    icon_w = 32 if with_icon else 0
    chip_w = min(W - 32, tw + icon_w + 22)
    x0 = (W - chip_w) / 2.0
    x1 = x0 + chip_w
    y0, y1 = 10, 46
    d.rounded_rectangle([x0, y0, x1, y1], radius=10, fill=(0, 60, 30, 220), outline=GREEN, width=2)
    tx = x0 + 12
    if with_icon:
        draw_construction_icon(d, x0 + 12 + 11, (y0 + y1) / 2, 10.0)
        tx = x0 + 12 + 30
    d.text((tx, (y0 + y1) / 2), text, fill=GREEN, font=f, anchor="lm")
    return (x0, y0, x1, y1)


def draw_voice_prompt(frame, text):
    d = ImageDraw.Draw(frame, "RGBA")
    f = base.font(12, bold=True)
    tw = d.textlength(text, font=f)
    x0 = (W - (tw + 20)) / 2.0
    d.rounded_rectangle([x0, 10, x0 + tw + 20, 40], radius=8, fill=(0, 60, 30, 230), outline=GREEN, width=2)
    # 마이크 아이콘(도형)
    mx, my = x0 + 14, 25
    d.rounded_rectangle([mx - 3, my - 7, mx + 3, my + 1], radius=3, outline=GREEN, width=2)
    d.arc([mx - 6, my - 3, mx + 6, my + 6], 0, 180, fill=GREEN, width=2)
    d.line([(mx, my + 6), (mx, my + 9)], fill=GREEN, width=2)
    d.text((x0 + 24, my), text, fill=GREEN, font=f, anchor="lm")


def center_ar(frame, geom):
    v44.draw_straight_v44(frame, 0.10, geom)
    return frame


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_2/preview_glasses_v5_2.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    c = (37.4563, 126.7052)
    route = [c, (c[0] + 0.0019, c[1]), (c[0] + 0.0019, c[1] + 0.0016)]
    hz, bottom_frac = 0.42, 0.2925
    geom = v44.v44_geom(W, H, hz, bottom_frac, 0.0, 0.0)

    # ① 직진 안내 — 겸용 4차선(SR)도 S 만(우회전 굵게 없음) + 서울 실시간 신호
    f1 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=48, limit=50, over=False, eta_text="21:58",
        maneuver="straight", distance_text="180m", road_text="만수로", icon="car",
        lanes=(),  # 차선은 v5.2 규칙으로 직접 그린다
    )
    center_ar(f1, geom)
    v46.draw_after_minimap(f1, c, route, None, camera_dist=300, cam_limit=50)
    draw_lanes_v52(f1, ("S", "S", "S", "SR"), "straight")
    v50.draw_signal_badge(f1, "[▲ 진행 12s]")
    draw_battery(f1, 84)

    # ② 좌회전 안내 — 좌회전 차선만 굵게 + 정지 신호
    f2 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=32, limit=50, over=False, eta_text="21:58",
        maneuver="left", distance_text="120m", road_text="구월사거리", icon="car",
        lanes=(),
    )
    center_ar(f2, geom)
    v46.draw_after_minimap(f2, c, route, None, camera_dist=300, cam_limit=50)
    draw_lanes_v52(f2, ("L", "L", "S", "SR"), "left")
    v50.draw_signal_badge(f2, "[■ 정지 25s]")
    draw_battery(f2, 84)

    # ③ 공사중 알림 — 공사 그림 아이콘 + TOD 추정 배지
    f3 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=26, limit=50, over=False, eta_text="21:58",
        maneuver="straight", distance_text="90m", road_text="인천대로", icon="car",
        lanes=(),
    )
    center_ar(f3, geom)
    v46.draw_after_minimap(f3, c, route, None, camera_dist=300, cam_limit=50)
    draw_lanes_v52(f3, ("S", "S", "SR"), "straight")
    chip = draw_road_alert_chip(f3, "공사중 120m", with_icon=True)
    v50.draw_signal_badge(f3, "[⏱ 18s·추정]")
    draw_battery(f3, 84)

    # ④ 음성 제보 대기 — 배터리 미수신(--%)
    f4 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=0, limit=50, over=False, eta_text="21:58",
        maneuver="straight", distance_text="30m", road_text="만수로", icon="car",
        lanes=(),
    )
    center_ar(f4, geom)
    v46.draw_after_minimap(f4, c, route, None, camera_dist=300, cam_limit=50)
    draw_lanes_v52(f4, ("S", "S", "S", "S"), "straight")
    draw_voice_prompt(f4, "음성 제보 대기 중...")
    draw_battery(f4, None)

    # ── 화소 검증 ────────────────────────────────────────────────
    a1, a2, a3, a4 = [np.asarray(f).astype(int) for f in (f1, f2, f3, f4)]

    def bright(a, box):
        sub = a[box[1]:box[3], box[0]:box[2], :]
        return int(((sub[..., 1] >= 200) & (sub[..., 0] <= 60)).sum())

    # ① 차선 줄: v5.2 직진 안내에서는 모든 칸이 '비활성(연한 초록)' — 굵은 활성 화살표 없음
    # 밑줄 바(아래 4px)를 뺀 화살표 부분만 잰다
    lane_box = (CENTER_X0 + 4, TOP_H + 20, CENTER_X1 - 4, TOP_H + 42)
    bright_lane = bright(a1, lane_box)
    bright_lane2 = bright(a2, lane_box)
    # ① 직진: 모든 칸이 연한 초록(비활성) → 밝은 초록 화살표(LANE_ON)가 적다
    # ② 좌회전: 좌회전 가능 차선(2칸)만 굵고 밝다
    # ① 직진: 4칸 모두 S(강조) 로 굵게 — SR 의 우회전 화살표는 없다(정책 함수 확인)
    assert emphasized_cell("SR", "straight") == "S"
    assert emphasized_cell("SR", "right") == "SR"
    assert bright_lane > 150, f"① 차선 화살표 화소 부족 {bright_lane}"
    # ② 좌회전: 좌회전 가능 2칸만 강조 → ①(4칸 강조)보다 밝은 화소가 적다
    assert 60 < bright_lane2 < bright_lane, f"② 좌회전 활성 차선 화소 {bright_lane2} vs ① {bright_lane}"
    # ①·② 모두 권장 차선 밑줄 바가 있다
    assert bright(a1, (CENTER_X0 + 4, TOP_H + 44, CENTER_X1 - 4, TOP_H + 48)) > 80, "① 직진 권장 차선 밑줄 없음"
    assert bright(a2, (CENTER_X0 + 4, TOP_H + 44, CENTER_X1 - 4, TOP_H + 48)) > 40, "② 좌회전 권장 차선 밑줄 없음"

    # ①·②·③ 상단 오른쪽 배터리 % 글자
    bat_box = (W - 90, 6, W, 30)
    assert bright(a1, bat_box) > 120, "① 배터리 84% 화소 부족"
    assert bright(a3, bat_box) > 120, "③ 배터리 84% 화소 부족"
    # ④ 미수신 --% : 84% 자리 글자가 다르다(픽셀 차이)
    diff_bat = int((np.abs(a1[6:30, W - 90:W, :] - a4[6:30, W - 90:W, :]).sum(axis=-1) > 30).sum())
    assert diff_bat > 30, f"④ 배터리 미수신 표시 차이 부족 {diff_bat}"

    # ③ 공사 그림 아이콘 — 칩 왼쪽 아이콘 자리에 밝은 녹색 화소, 텍스트 오른쪽에도 글자
    icon_box = (int(chip[0]) + 6, int(chip[1]) + 4, int(chip[0]) + 40, int(chip[3]) - 4)
    icon_px = bright(a3, icon_box)
    assert icon_px > 120, f"③ 공사 그림 아이콘 화소 부족 {icon_px}"
    # ③ TOD 배지 `추정` 글자(가운데 아래)
    sig_box = (CENTER_X0 + 4, v50.SIGNAL_TOP, CENTER_X1 - 4, v50.SIGNAL_TOP + v50.SIGNAL_H)
    assert bright(a3, sig_box) > 250, "③ TOD 추정 배지 화소 부족"

    # ④ 음성 제보 대기 칩
    prompt_box = (W // 2 - 110, 8, W // 2 + 110, 42)
    assert bright(a4, prompt_box) > 200, "④ 음성 제보 대기 칩 화소 부족"

    items = [
        (f1, "① v5.2 직진 — 겸용 4차선(SR)도 S 만(우회전 굵게 없음) · `[▲ 진행 12s]` 서울 실시간 · 배터리 84%"),
        (f2, "② v5.2 좌회전 — 좌회전 차선만 굵게 · `[■ 정지 25s]` · 중앙 아이콘·AR·차선폭 모두 좌회전 기준"),
        (f3, "③ v5.2 공사중 알림 — `공사중 120m` 칩 + 단색 녹색(#00FF66) 공사 그림 · `[⏱ 18s·추정]` 인천 TOD"),
        (f4, "④ v5.2 음성 제보 대기 — 안경테 1회 터치 후 `음성 제보 대기 중...` · 배터리 미수신 `--%`"),
    ]
    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (W * len(items) + gap * (len(items) + 1), H + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (W + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + H + 8), cap, fill=(170, 170, 170), font=v43.font(9))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — lane px {bright_lane}→{bright_lane2}, battery px {bright(a1, bat_box)}, "
          f"construction icon px {icon_px}, tod badge px {bright(a3, sig_box)}, voice prompt px {bright(a4, prompt_box)}")


if __name__ == "__main__":
    main()
