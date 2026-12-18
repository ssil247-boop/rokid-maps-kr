#!/usr/bin/env python3
"""
v4.2 폰 앱 예상화면 (1080x1920 세 장면) — **AR 설정 화면 (v4.2 반영)**.

  · 도보 중앙 AR 화살표            (기본 ON) — 두꺼운 입체 5중 셰브론 · 목적지 80m 이내 원형 타겟+핀
  · 차량 중앙 AR 안내               (기본 ON) — 사다리꼴 레일 · 직진 5중 셰브론 · 교차로 가로 연속 셰브론
  · 카메라 보조 AR (코너 보정·실험)  (기본 OFF) — 코너 50m + 교차로 통과 후 10초 차선폭·중심 보정 → 레일 반영
  · AR 애니메이션 (스르륵)          (기본 ON) — OFF 면 펄스 흐름·회전 보간을 멈추고 정적으로 고정 표시

① 기본 상태 — 도보 ON · 차량 ON · 카메라 OFF · AR 애니메이션 ON
② AR 애니메이션 OFF — 움직임 없이 정적 고정 표시 (스위치 OFF)
③ 카메라 스위치를 켠 상태 — 권한 허용 토스트 "카메라 보조 AR을 켰습니다 — 코너 50m 전방·교차로 통과 후 10초 보정"

사용: python3 tools/phone_preview_v242.py screenshots/preview_phone_v4_2.png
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
ROW_H = 196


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
        "desc": "도보 3분할 HUD 발앞 보도에 두꺼운 입체 5중 셰브론을 띄웁니다 (목적지 80m 이내면 원형 타겟·핀 표시 · 고개를 돌리면 그 방향으로 회전)",
    },
    {
        "id": "drive",
        "title": "차량 중앙 AR 안내",
        "desc": "차량 주행 중 노면에 차선폭 사다리꼴 레일과 직진 셰브론, 교차로 좌·우회전 가로 연속 셰브론(<<<<< / >>>>>), 차선변경 유도 화살표를 띄웁니다",
    },
    {
        "id": "camera",
        "title": "카메라 보조 AR (코너 보정·실험)",
        "desc": "회전·코너 50m 전방 소실점 보정에 더해 교차로 통과 직후 10초 안에 차선폭·중심을 보정합니다 — 사다리꼴 레일 폭·위치에 반영 (기본 OFF · 카메라 권한 필요)",
    },
    {
        "id": "anim",
        "title": "AR 애니메이션 (스르륵)",
        "desc": "켜면 흐르는 셰브론 펄스와 회전·차선 보간이 스르륵 움직이고, 끄면 움직임 없이 정적으로 고정 표시합니다 (기본 ON)",
    },
]

NOTE_LINES = [
    "도보 입체 5중 셰브론 · 목적지 80m 이내 원형 타겟+핀 · 2.0초 주기 스르륵",
    "차량 사다리꼴 레일(y 285~415) · 직진 5중 셰브론 · 교차로 좌/우 가로 연속 셰브론(<<<<< / >>>>>)",
]

CARD_LINES = [
    "도보 가까움 띠 두께 6.5% → 먼 곳 2.2% · 밝기 1.0 → 0.55 — 두꺼운 이중 테두리 띠 5중 셰브론",
    "차선폭 사다리꼴 레일(위 0.345 · 아래 0.55×폭) · 카메라 보정(0.75~1.25 · -1~1)을 레일 폭·위치에 반영",
]


def render_settings(on_map, toast=None):
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)

    text(d, (48, 76), "설정", 56, TITLE, anchor="lm", bold=True)
    text(d, (W - 48, 80), "Balni 내비 v4.2", 28, DESC, anchor="rm")
    d.line([(0, 150), (W, 150)], fill=DIVIDER, width=2)

    y = 180
    text(d, (48, y + 18), "AR · 증강현실 안내", 34, ACCENT, anchor="lm", bold=True)
    y += 52
    note_lines = []
    for base_line in NOTE_LINES:
        note_lines.extend(wrap_lines(d, base_line, 25, W - 72 - 48))
    note_h = 24 + len(note_lines) * 32 + 10
    d.rounded_rectangle([36, y, W - 36, y + note_h], radius=16, fill=(24, 34, 28), outline=(40, 70, 52), width=2)
    for k, ln in enumerate(note_lines):
        text(d, (60, y + 24 + k * 32), ln, 25, (140, 210, 165), anchor="la")
    y += note_h + 20

    switch_w, switch_h = 104, 56
    row_y0 = y
    for i, row in enumerate(AR_ROWS):
        on = on_map[row["id"]]
        d.rounded_rectangle([24, y, W - 24, y + ROW_H], radius=18, fill=CARD, outline=EDGE, width=2)
        text(d, (52, y + 44), row["title"], 40, TITLE, anchor="lm", bold=True)
        draw_switch(d, W - 52 - switch_w, y + 20, switch_w, switch_h, on)
        badge = "ON" if on else "OFF"
        bcol = ACCENT if on else (150, 150, 150)
        bx = W - 52 - switch_w - 22
        d.rounded_rectangle([bx - 84, y + 26, bx, y + 70], radius=12,
                            fill=(0, 50, 30) if on else (44, 44, 44), outline=bcol, width=2)
        text(d, ((bx - 84 + bx) / 2, y + 48), badge, 26, bcol, anchor="mm", bold=True)
        lines = wrap_lines(d, row["desc"], 26, W - 52 - 52)
        ty = y + 92
        for ln in lines[:3]:
            text(d, (52, ty), ln, 26, DESC, anchor="la")
            ty += 33
        y += ROW_H + 16

    y += 4
    card_lines = []
    for base_line in CARD_LINES:
        card_lines.extend(wrap_lines(d, base_line, 25, W - 44 - 60))
    card_h = 64 + len(card_lines) * 34 + 12
    d.rounded_rectangle([24, y, W - 24, y + card_h], radius=18, fill=CARD, outline=EDGE, width=2)
    text(d, (52, y + 36), "AR 애니메이션 v4.2", 30, TITLE, anchor="lm", bold=True)
    for k, ln in enumerate(card_lines):
        text(d, (52, y + 70 + k * 34), ln, 25, DESC, anchor="la")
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
    assert green[170:260, 40:600].sum() > 800, f"{kind}: AR 섹션 헤더 없음"
    edge_right = light[:, W - 22:].sum() + gray_text(img)[:, W - 22:].sum()
    assert edge_right < 50, f"{kind}: 오른쪽 끝 글자 잘림 의심 ({int(edge_right)} px)"

    y = row_y0
    for i, row in enumerate(AR_ROWS):
        band = a[y + 10:y + ROW_H - 10]
        rr, gg, bb = band[..., 0].astype(int), band[..., 1].astype(int), band[..., 2].astype(int)
        assert ((rr > 200) & (gg > 200) & (bb > 200)).sum() > 1500, f"{kind}: {row['id']} 행 제목 없음"
        sw = band[:, W - 52 - 104:W - 52]
        if on_map[row["id"]]:
            assert ((sw[..., 1].astype(int) > 150) & (sw[..., 0].astype(int) < 80)).sum() > 800, \
                f"{kind}: {row['id']} 스위치 ON 색 없음"
        else:
            assert (sw[..., 0].astype(int) > 150).sum() > 800 and (sw[..., 1].astype(int) < 120).sum() > 400, \
                f"{kind}: {row['id']} 스위치 OFF 색 없음"
        desc_band = band[ROW_H - 125:ROW_H - 8, :W - 100]
        gray = (desc_band[..., 0] > 80) & (desc_band[..., 0] < 160) & (desc_band[..., 1] > 80) & (desc_band[..., 1] < 160)
        assert gray.sum() > 600, f"{kind}: {row['id']} 설명 줄 없음"
        # 설명 줄이 카드 밖으로 넘치지 않는다
        below = a[y + ROW_H + 2:y + ROW_H + 10, 40:W - 40]
        assert (below[..., 0] > 80).sum() < 20, f"{kind}: {row['id']} 설명이 카드 밖으로 넘침"
        y += ROW_H + 16

    if kind == "camera_on":
        toast_band = a[H - 180:H - 80]
        assert ((toast_band[..., 1].astype(int) > 110) & (toast_band[..., 0].astype(int) < 90)).sum() > 1500, \
            "camera_on: 권한 허용 토스트 없음"
    return int(green.sum())


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_phone_v4_2.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    panels = [
        (render_settings({"walk": True, "drive": True, "camera": False, "anim": True}),
         {"walk": True, "drive": True, "camera": False, "anim": True}, "camera_off",
         "① 설정 — v4.2: 도보 입체 5중(목적지 80m 원형 핀) · 차량 사다리꼴 레일·가로 셰브론 · AR 애니메이션 ON"),
        (render_settings({"walk": True, "drive": True, "camera": False, "anim": False}),
         {"walk": True, "drive": True, "camera": False, "anim": False}, "anim_off",
         "② AR 애니메이션 OFF — 펄스 흐름·회전 보간을 멈추고 움직임 없이 정적 고정 표시"),
        (render_settings(
            {"walk": True, "drive": True, "camera": True, "anim": True},
            toast="카메라 보조 AR을 켰습니다 — 코너 50m 전방·교차로 통과 후 10초 보정"),
         {"walk": True, "drive": True, "camera": True, "anim": True}, "camera_on",
         "③ 카메라 보조 ON — 코너 50m + 교차로 통과 후 10초 차선폭·중심 보정 → 사다리꼴 레일 반영"),
    ]
    gs = []
    for (p, y0), on_map, kind, _ in panels:
        gs.append(verify_panel(p, kind, on_map, y0))

    sheet = Image.new("RGB", (W * len(panels) + GAP * (len(panels) + 1), H + CAP + GAP * 2), BG)
    d = ImageDraw.Draw(sheet)
    for i, ((p, _), _, _, cap) in enumerate(panels):
        x = GAP + i * (W + GAP)
        sheet.paste(p, (x, GAP))
        text(d, (x + 6, GAP + H + 18), cap, 24, (190, 196, 200), anchor="la")
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — v4.2 AR switches 4종(도보·차량·카메라·AR 애니메이션 ON/OFF), green px={gs}")


if __name__ == "__main__":
    main()
