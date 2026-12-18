#!/usr/bin/env python3
"""
v4.3 폰 앱 예상화면 (1080x1920 세 장면) — **AR 설정 화면 (v4.3 반영)**.

  · 도보 중앙 AR 화살표              (기본 ON)  — 두꺼운 입체 5중 셰브론 · 3.0초 주기 Ease-In-Out
  · 차량 중앙 AR 안내                 (기본 ON)  — 사다리꼴 레일 · 카메라 보조 AR 켜면 안경 카메라 차선 정렬
  · 카메라 보조 AR (코너 보정·실험)    (기본 OFF) — 안경 자체 카메라로 1.8초마다 전방 차선을 읽어 레일 정렬
  · 필요할 때만 차량 AR 켜기 (v4.3)    (기본 OFF) — 직진 평상시 숨김 · 회전 250m·차선변경·IC/JC 진입 때만
  · AR 애니메이션 (스르륵)             (기본 ON)  — 3.0초 주기 사인 Ease-In-Out 페이드 인·아웃

① 기본 — 도보 ON · 차량 ON · 카메라 OFF · 필요할 때만 AR OFF · AR 애니메이션 ON
② 필요할 때만 차량 AR 켜기 ON (+ 카메라 ON) — 직진 평상시 숨김 / 교차로 회전·차선변경·IC/JC 자동 ON
③ 카메라 보조 AR ON 토스트 — 안경 카메라 차선 정렬 (1.8초 저주기 스냅샷)

사용: python3 tools/phone_preview_v243.py screenshots/preview_phone_v4_3.png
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
ROW_H = 168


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
        "desc": "도보 3분할 HUD 발앞 보도에 두꺼운 입체 5중 셰브론을 띄웁니다 (3.0초 스르륵 · 목적지 80m 이내 원형 타겟·핀)",
    },
    {
        "id": "drive",
        "title": "차량 중앙 AR 안내",
        "desc": "차선폭 사다리꼴 레일과 직진 셰브론, 교차로 좌·우회전 가로 연속 셰브론(<<<<< / >>>>>), 차선변경 유도 화살표 — 카메라 보조 AR을 켜면 안경 카메라로 실제 차선에 맞춥니다",
    },
    {
        "id": "camera",
        "title": "카메라 보조 AR (코너 보정·실험)",
        "desc": "코너 50m 전방 소실점 보정 + 교차로 통과 후 10초 차선폭·중심 보정, 안경 자체 카메라로 1.8초마다 전방 차선을 읽어 사다리꼴 레일을 실제 차선에 맞춥니다 (기본 OFF · 카메라 권한 필요)",
    },
    {
        "id": "turnOnly",
        "title": "필요할 때만 차량 AR 켜기",
        "desc": "켜면 직진 평상시 차량 AR을 숨겨 눈 피로를 줄이고, 교차로 회전(좌·우회전·유턴 250m 이내)·차선 변경·나들목/분기점/IC/JC 진입 때만 자동으로 켭니다 (기본 OFF · 도보 AR은 그대로)",
    },
    {
        "id": "anim",
        "title": "AR 애니메이션 (스르륵)",
        "desc": "켜면 흐르는 셰브론 펄스와 회전·차선 보간이 3.0초 주기로 스르륵 움직이고, 끄면 움직임 없이 고정 표시합니다 (기본 ON)",
    },
]

NOTE_LINES = [
    "v4.3: 안경 카메라 차선 정렬(1.8초 스냅샷) · 3.0초 주기 사인 Ease-In-Out · 필요할 때만 차량 AR",
]

CARD_LINES = [
    "레일 상단 y(소실점 부근) · 상/하단 반폭 · 중심 오프셋을 실제 차선에 부드럽게 보간 (τ 450ms)",
    "필요할 때만: 좌·우회전·유턴 250m 이내 · 차선변경(lane_left/right) · 나들목/분기점/IC/JC 진입에만 자동 ON",
]


def render_settings(on_map, toast=None):
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)

    text(d, (48, 76), "설정", 56, TITLE, anchor="lm", bold=True)
    text(d, (W - 48, 80), "Balni 내비 v4.3", 28, DESC, anchor="rm")
    d.line([(0, 150), (W, 150)], fill=DIVIDER, width=2)

    y = 176
    text(d, (48, y + 18), "AR · 증강현실 안내", 34, ACCENT, anchor="lm", bold=True)
    y += 50
    note_lines = []
    for base_line in NOTE_LINES:
        note_lines.extend(wrap_lines(d, base_line, 25, W - 72 - 48))
    note_h = 24 + len(note_lines) * 32 + 10
    d.rounded_rectangle([36, y, W - 36, y + note_h], radius=16, fill=(24, 34, 28), outline=(40, 70, 52), width=2)
    for k, ln in enumerate(note_lines):
        text(d, (60, y + 24 + k * 32), ln, 25, (140, 210, 165), anchor="la")
    y += note_h + 18

    switch_w, switch_h = 104, 56
    row_y0 = y
    for i, row in enumerate(AR_ROWS):
        on = on_map[row["id"]]
        d.rounded_rectangle([24, y, W - 24, y + ROW_H], radius=18, fill=CARD, outline=EDGE, width=2)
        text(d, (52, y + 40), row["title"], 38, TITLE, anchor="lm", bold=True)
        draw_switch(d, W - 52 - switch_w, y + 18, switch_w, switch_h, on)
        badge = "ON" if on else "OFF"
        bcol = ACCENT if on else (150, 150, 150)
        bx = W - 52 - switch_w - 22
        d.rounded_rectangle([bx - 84, y + 24, bx, y + 66], radius=12,
                            fill=(0, 50, 30) if on else (44, 44, 44), outline=bcol, width=2)
        text(d, ((bx - 84 + bx) / 2, y + 45), badge, 26, bcol, anchor="mm", bold=True)
        lines = wrap_lines(d, row["desc"], 24, W - 52 - 52)
        ty = y + 78
        for ln in lines[:3]:
            text(d, (52, ty), ln, 24, DESC, anchor="la")
            ty += 29
        y += ROW_H + 14

    y += 4
    card_lines = []
    for base_line in CARD_LINES:
        card_lines.extend(wrap_lines(d, base_line, 24, W - 44 - 60))
    card_h = 60 + len(card_lines) * 32 + 10
    d.rounded_rectangle([24, y, W - 24, y + card_h], radius=18, fill=CARD, outline=EDGE, width=2)
    text(d, (52, y + 34), "v4.3 차선 정렬 · 필요할 때만 AR", 29, TITLE, anchor="lm", bold=True)
    for k, ln in enumerate(card_lines):
        text(d, (52, y + 66 + k * 32), ln, 24, DESC, anchor="la")
    y += card_h
    assert y < H - 240, f"layout overflows: {y}"

    if toast:
        tw = d.textlength(toast, font=font(28)) + 80
        tx0 = (W - tw) / 2
        ty0 = H - 170
        d.rounded_rectangle([tx0, ty0, tx0 + tw, ty0 + 78], radius=39, fill=TOAST_BG, outline=TOAST_EDGE, width=2)
        d.ellipse([tx0 + 28, ty0 + 28, tx0 + 50, ty0 + 50], fill=ACCENT)
        text(d, (tx0 + 62, ty0 + 39), toast, 28, (210, 255, 225), anchor="lm", bold=True)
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
    assert green[166:256, 40:600].sum() > 800, f"{kind}: AR 섹션 헤더 없음"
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
        desc_band = band[ROW_H - 95:ROW_H - 6, :W - 100]
        gray = (desc_band[..., 0] > 80) & (desc_band[..., 0] < 160) & (desc_band[..., 1] > 80) & (desc_band[..., 1] < 160)
        assert gray.sum() > 600, f"{kind}: {row['id']} 설명 줄 없음"
        below = a[y + ROW_H + 2:y + ROW_H + 10, 40:W - 40]
        assert (below[..., 0] > 80).sum() < 20, f"{kind}: {row['id']} 설명이 카드 밖으로 넘침"
        y += ROW_H + 14

    if kind == "camera_on":
        toast_band = a[H - 180:H - 80]
        assert ((toast_band[..., 1].astype(int) > 110) & (toast_band[..., 0].astype(int) < 90)).sum() > 1500, \
            "camera_on: 권한 허용 토스트 없음"
    return int(green.sum())


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_phone_v4_3.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    base_on = {"walk": True, "drive": True, "camera": False, "turnOnly": False, "anim": True}
    turn_on = {"walk": True, "drive": True, "camera": True, "turnOnly": True, "anim": True}
    panels = [
        (render_settings(base_on),
         base_on, "camera_off",
         "① v4.3 기본 설정 — 도보 ON · 차량 ON · 카메라 OFF · 필요할 때만 차량 AR OFF · AR 애니메이션 ON(3.0초)"),
        (render_settings(turn_on),
         turn_on, "turn_only",
         "② 필요할 때만 차량 AR ON — 직진 평상시 숨김 / 교차로 회전 250m·차선변경·IC/JC 진입 때만 자동 ON"),
        (render_settings(turn_on, toast="카메라 보조 AR을 켰습니다 — 안경 카메라 차선 정렬"),
         turn_on, "camera_on",
         "③ 카메라 보조 AR ON — 안경 카메라로 1.8초마다 전방 차선을 읽어 사다리꼴 레일을 실제 차선에 맞춤"),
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
    print(f"pixel check OK — v4.3 AR switches 5종(도보·차량·카메라·필요할 때만 AR·애니메이션), green px={gs}")


if __name__ == "__main__":
    main()
