#!/usr/bin/env python3
"""
v4.1 폰 앱 예상화면 (1080x1920 두 장면) — **AR 설정 화면 (v4.1 반영)**.

  · 도보 중앙 AR 화살표            (기본 ON) — 발앞 보도 높이 y 275~405 · 5중 셰브론
  · 차량 중앙 AR 안내               (기본 ON) — 노면 높이 y 285~415 · 직진/좌회전/우회전 · 차선변경
  · 카메라 보조 AR (코너 보정·실험)  (기본 OFF) — 코너 50m 소실점 + 교차로 통과 후 10초 차선폭·중심 보정

① 스위치 기본 상태 — 도보 ON · 차량 ON · 카메라 OFF
② 카메라 스위치를 켠 상태 — 권한 허용 토스트 "카메라 보조 AR을 켰습니다 — 코너 50m 전방·교차로 통과 후 10초 보정"

사용: python3 tools/phone_preview_v241.py screenshots/preview_phone_v4_1.png
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import phone_preview_v238 as v38  # noqa: E402
import phone_preview_v240 as v40  # noqa: E402

W, H = v38.W, v38.H
GAP, CAP = v38.GAP, v38.CAP

BG = (18, 18, 18)
CARD = (28, 30, 32)
EDGE = (58, 60, 62)
TITLE = (224, 224, 224)
DESC = (117, 117, 117)
ACCENT = (0, 230, 118)
DIVIDER = (42, 42, 42)
TOAST_BG = (34, 46, 40)
TOAST_EDGE = (0, 150, 80)


def font(size, bold=False):
    return v38.font(size)


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v40.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def wrap_lines(d, s, size, max_w):
    return v40.wrap_lines(d, s, size, max_w)


draw_switch = v40.draw_switch

AR_ROWS = [
    {
        "id": "walk",
        "title": "도보 중앙 AR 화살표",
        "desc": "도보 3분할 HUD 발앞 보도 높이(y 275~405)에 5중 셰브론 3D 화살표를 띄웁니다 (고개를 돌리면 그 방향으로 회전)",
    },
    {
        "id": "drive",
        "title": "차량 중앙 AR 안내",
        "desc": "차량 주행 중 안경 노면 높이(y 285~415)에 직진·좌회전·우회전 셰브론과 차선변경 유도 화살표를 띄웁니다",
    },
    {
        "id": "camera",
        "title": "카메라 보조 AR (코너 보정·실험)",
        "desc": "회전·코너 50m 전방 소실점 보정 + 교차로 통과 직후 10초 안에 차선폭(0.75~1.25)·중심(-1~1) 보정 (기본 OFF · 카메라 권한 필요)",
    },
]

NOTE_LINES = [
    "5중 셰브론 · 펄스 도보 2.0초·차량 1.9초 · 보간 τ 340ms(차선 슬라이드 380ms)",
    "차량 AR 노면 높이 y 285~415 · 교차로 직진/좌회전/우회전 · 교차로 통과 후 차선폭·중심 보정",
]

CARD_LINES = [
    "셰브론 5개 · 펄스 도보 2.0초·차량 1.9초 · 보간 τ 340ms·슬라이드 380ms — 스르륵 더 느리게",
    "교차로 통과 후 카메라 차선폭 0.75~1.25 · 차로 중심 -1~1 → AR 폭·수평 위치 보정 (카메라 OFF면 1.0/0.0)",
]


def render_settings(on_map, toast=None):
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)

    text(d, (48, 76), "설정", 56, TITLE, anchor="lm", bold=True)
    text(d, (W - 48, 80), "Balni 내비 v4.1", 28, DESC, anchor="rm")
    d.line([(0, 150), (W, 150)], fill=DIVIDER, width=2)

    y = 190
    text(d, (48, y + 20), "AR · 증강현실 안내", 34, ACCENT, anchor="lm", bold=True)
    y += 58
    note_lines = []
    for base_line in NOTE_LINES:
        note_lines.extend(wrap_lines(d, base_line, 26, W - 72 - 48))
    note_h = 30 + len(note_lines) * 34 + 12
    d.rounded_rectangle([36, y, W - 36, y + note_h], radius=16, fill=(24, 34, 28), outline=(40, 70, 52), width=2)
    for k, ln in enumerate(note_lines):
        text(d, (60, y + 28 + k * 34), ln, 26, (140, 210, 165), anchor="la")
    y += note_h + 26

    row_h = 190
    switch_w, switch_h = 104, 56
    row_y0 = y
    for i, row in enumerate(AR_ROWS):
        on = on_map[row["id"]]
        d.rounded_rectangle([24, y, W - 24, y + row_h], radius=18, fill=CARD, outline=EDGE, width=2)
        text(d, (52, y + 46), row["title"], 40, TITLE, anchor="lm", bold=True)
        draw_switch(d, W - 52 - switch_w, y + 22, switch_w, switch_h, on)
        badge = "ON" if on else "OFF"
        bcol = ACCENT if on else (150, 150, 150)
        bx = W - 52 - switch_w - 22
        d.rounded_rectangle([bx - 84, y + 28, bx, y + 72], radius=12,
                            fill=(0, 50, 30) if on else (44, 44, 44), outline=bcol, width=2)
        text(d, ((bx - 84 + bx) / 2, y + 50), badge, 26, bcol, anchor="mm", bold=True)
        lines = wrap_lines(d, row["desc"], 28, W - 52 - 52)
        ty = y + 96
        for ln in lines[:3]:
            text(d, (52, ty), ln, 28, DESC, anchor="la")
            ty += 38
        y += row_h + 20

    y += 6
    card_lines = []
    for base_line in CARD_LINES:
        card_lines.extend(wrap_lines(d, base_line, 26, W - 44 - 60))
    card_h = 70 + len(card_lines) * 36 + 14
    d.rounded_rectangle([24, y, W - 24, y + card_h], radius=18, fill=CARD, outline=EDGE, width=2)
    text(d, (52, y + 40), "AR 애니메이션 v4.1", 30, TITLE, anchor="lm", bold=True)
    for k, ln in enumerate(card_lines):
        text(d, (52, y + 76 + k * 36), ln, 26, DESC, anchor="la")
    y += card_h
    assert y < H - 240, f"layout overflows: {y}"

    if toast:
        tw = d.textlength(toast, font=font(30)) + 80
        tx0 = (W - tw) / 2
        ty0 = H - 170
        d.rounded_rectangle([tx0, ty0, tx0 + tw, ty0 + 78], radius=39, fill=TOAST_BG, outline=TOAST_EDGE, width=2)
        d.ellipse([tx0 + 28, ty0 + 28, tx0 + 50, ty0 + 50], fill=ACCENT)
        text(d, (tx0 + 62, ty0 + 39), toast, 30, (210, 255, 225), anchor="lm", bold=True)
    return img, row_y0


def gray_text(img):
    a = np.asarray(img)
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    return (r > 90) & (r < 180) & (g > 90) & (g < 180) & (b > 90) & (b < 180)


def verify_panel(img, kind, on_map, row_y0):
    a = np.asarray(img)
    r, g, b = a[..., 0].astype(int), a[..., 1].astype(int), a[..., 2].astype(int)
    light = (r > 200) & (g > 200) & (b > 200)
    assert light[40:120, 40:400].sum() > 2000, f"{kind}: 설정 타이틀 없음"
    green = (g > 180) & (r < 60) & (b > 60) & (b < 180)
    assert green[180:270, 40:600].sum() > 800, f"{kind}: AR 섹션 헤더 없음"
    edge_right = light[:, W - 22:].sum() + gray_text(img)[:, W - 22:].sum()
    assert edge_right < 50, f"{kind}: 오른쪽 끝 글자 잘림 의심 ({int(edge_right)} px)"

    y = row_y0
    row_h = 190
    for i, row in enumerate(AR_ROWS):
        band = a[y + 10:y + row_h - 10]
        rr, gg, bb = band[..., 0].astype(int), band[..., 1].astype(int), band[..., 2].astype(int)
        assert ((rr > 200) & (gg > 200) & (bb > 200)).sum() > 1500, f"{kind}: {row['id']} 행 제목 없음"
        sw = band[:, W - 52 - 104:W - 52]
        if on_map[row["id"]]:
            assert ((sw[..., 1].astype(int) > 150) & (sw[..., 0].astype(int) < 80)).sum() > 800, \
                f"{kind}: {row['id']} 스위치 ON 색 없음"
        else:
            assert (sw[..., 0].astype(int) > 150).sum() > 800 and (sw[..., 1].astype(int) < 120).sum() > 400, \
                f"{kind}: {row['id']} 스위치 OFF 색 없음"
        desc_band = band[row_h - 120:row_h - 10, :W - 100]
        gray = (desc_band[..., 0] > 80) & (desc_band[..., 0] < 160) & (desc_band[..., 1] > 80) & (desc_band[..., 1] < 160)
        assert gray.sum() > 600, f"{kind}: {row['id']} 설명 줄 없음"
        y += row_h + 20

    if kind == "camera_on":
        toast_band = a[H - 180:H - 80]
        assert ((toast_band[..., 1].astype(int) > 110) & (toast_band[..., 0].astype(int) < 90)).sum() > 1500, \
            "camera_on: 권한 허용 토스트 없음"
    return int(green.sum())


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_phone_v4_1.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    p1, y0 = render_settings({"walk": True, "drive": True, "camera": False})
    p2, _ = render_settings(
        {"walk": True, "drive": True, "camera": True},
        toast="카메라 보조 AR을 켰습니다 — 코너 50m 전방·교차로 통과 후 10초 보정",
    )
    g1 = verify_panel(p1, "camera_off", {"walk": True, "drive": True, "camera": False}, y0)
    g2 = verify_panel(p2, "camera_on", {"walk": True, "drive": True, "camera": True}, y0)

    sheet = Image.new("RGB", (W * 2 + GAP * 3, H + CAP + GAP * 2), BG)
    d = ImageDraw.Draw(sheet)
    for i, (p, cap) in enumerate([
        (p1, "① 설정 — v4.1: 도보 5중(y 275~405) · 차량 직진/좌/우회전(y 285~415) · 카메라 보조(OFF)"),
        (p2, "② 카메라 보조 ON — 코너 50m + 교차로 통과 후 10초 차선폭·중심 보정"),
    ]):
        x = GAP + i * (W + GAP)
        sheet.paste(p, (x, GAP))
        text(d, (x + 6, GAP + H + 18), cap, 24, (190, 196, 200), anchor="la")
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — v4.1 AR switches 3종(도보 ON·차량 ON·카메라 OFF/ON), green px={g1}/{g2}")


if __name__ == "__main__":
    main()
