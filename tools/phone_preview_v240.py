#!/usr/bin/env python3
"""
v4.0 폰 앱 예상화면 (1080x1920 두 장면) — **설정 화면의 AR 스위치 3종**.

  · 도보 중앙 AR 화살표            (기본 ON)
  · 차량 중앙 AR 안내               (v4.0, 기본 ON)
  · 카메라 보조 AR (코너 보정·실험)  (v4.0, 기본 OFF · 켜면 카메라 권한 요청)

① 스위치 기본 상태 — 도보 ON · 차량 ON · 카메라 OFF
② 카메라 스위치를 켠 상태 — 권한 허용 토스트 "카메라 보조 AR을 켰습니다 — 코너 50m 전방에서만 동작합니다"

사용: python3 tools/phone_preview_v240.py screenshots/preview_phone_v4_0.png
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import phone_preview_v238 as v38  # noqa: E402

W, H = v38.W, v38.H
GAP, CAP = v38.GAP, v38.CAP

BG = (18, 18, 18)
CARD = (28, 30, 32)
EDGE = (58, 60, 62)
TITLE = (224, 224, 224)
DESC = (117, 117, 117)
ACCENT = (0, 230, 118)
ACCENT_DIM = (0, 150, 80)
DIVIDER = (42, 42, 42)
TOAST_BG = (34, 46, 40)
TOAST_EDGE = (0, 150, 80)


def font(size, bold=False):
    return v38.font(size)


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v38.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def wrap_lines(d, s, size, max_w):
    """최대 폭에 맞게 공백 기준 줄바꿈."""
    fnt = font(size)
    words = s.split(" ")
    lines, cur = [], ""
    for wd in words:
        trial = (cur + " " + wd).strip()
        if d.textlength(trial, font=fnt) > max_w and cur:
            lines.append(cur)
            cur = wd
        else:
            cur = trial
    if cur:
        lines.append(cur)
    return lines


def draw_switch(d, x, y, w, h, on):
    """앱의 Switch(thumbTint #00E676, trackTint #424242)를 크게 그린 스위치."""
    r = h / 2.0
    track = (66, 66, 66) if not on else (0, 120, 70)
    d.rounded_rectangle([x, y, x + w, y + h], radius=r, fill=track, outline=(80, 80, 80), width=2)
    cx = (x + w - r) if on else (x + r)
    cy = y + h / 2.0
    d.ellipse([cx - r + 4, cy - r + 4, cx + r - 4, cy + r - 4],
              fill=ACCENT if on else (190, 190, 190))


AR_ROWS = [
    {
        "id": "walk",
        "title": "도보 중앙 AR 화살표",
        "desc": "도보 3분할 HUD 정중앙에 진행 방향을 가리키는 3D 바닥 화살표를 띄웁니다 (고개를 돌리면 그 방향으로 회전)",
    },
    {
        "id": "drive",
        "title": "차량 중앙 AR 안내",
        "desc": "차량 주행 중 안경 중앙에 직진 셰브론·차선변경 유도 화살표를 띄웁니다",
    },
    {
        "id": "camera",
        "title": "카메라 보조 AR (코너 보정·실험)",
        "desc": "회전·코너 50m 전방에서만 2~3초 간격 전방 카메라로 소실점을 보정합니다 (기본 OFF · 카메라 권한 필요 · 발열·배터리 절약)",
    },
]


def render_settings(on_map, toast=None):
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)

    # 상단 타이틀 바
    text(d, (48, 76), "설정", 56, TITLE, anchor="lm", bold=True)
    text(d, (W - 48, 80), "Balni 내비 v4.0", 28, DESC, anchor="rm")
    d.line([(0, 150), (W, 150)], fill=DIVIDER, width=2)

    # 섹션 헤더
    y = 190
    text(d, (48, y + 20), "AR · 증강현실 안내", 34, ACCENT, anchor="lm", bold=True)
    y += 58
    note_lines = wrap_lines(d, "도보·대중교통 도보 구간 → 도보 AR ON · 버스·지하철 탑승 중 → 중앙 AR OFF(하단 3분할만)",
                            26, W - 72 - 48)
    note_h = 30 + len(note_lines) * 34 + 12
    d.rounded_rectangle([36, y, W - 36, y + note_h], radius=16, fill=(24, 34, 28), outline=(40, 70, 52), width=2)
    for k, ln in enumerate(note_lines):
        text(d, (60, y + 28 + k * 34), ln, 26, (140, 210, 165), anchor="la")

    y += note_h + 26
    row_h = 190
    switch_w, switch_h = 104, 56
    for i, row in enumerate(AR_ROWS):
        on = on_map[row["id"]]
        d.rounded_rectangle([24, y, W - 24, y + row_h], radius=18, fill=CARD, outline=EDGE, width=2)
        # 제목
        text(d, (52, y + 46), row["title"], 40, TITLE, anchor="lm", bold=True)
        # 스위치 (오른쪽 위)
        draw_switch(d, W - 52 - switch_w, y + 22, switch_w, switch_h, on)
        # 상태 배지
        badge = "ON" if on else "OFF"
        bcol = ACCENT if on else (150, 150, 150)
        bx = W - 52 - switch_w - 22
        d.rounded_rectangle([bx - 84, y + 28, bx, y + 72], radius=12,
                            fill=(0, 50, 30) if on else (44, 44, 44), outline=bcol, width=2)
        text(d, ((bx - 84 + bx) / 2, y + 50), badge, 26, bcol, anchor="mm", bold=True)
        # 설명 — 줄바꿈(최대 폭 text_w)
        lines = wrap_lines(d, row["desc"], 28, W - 52 - 52)
        ty = y + 96
        for ln in lines[:3]:
            text(d, (52, ty), ln, 28, DESC, anchor="la")
            ty += 38
        y += row_h + 20

    # 하단 안내 카드 (줄바꿈으로 잘림 방지)
    y += 6
    card_lines = []
    for base_line in (
        "셰브론 펄스 1.4~1.5초 · 60fps 보간(16ms당 약 0.06, 반감기 약 0.18초) — 스르륵 부드럽게",
        "코너 카메라 보조: 회전 50m 전방에서만 2.5초 간격 스냅샷 · 보정 ±12° · 권한 없으면 나침반+GPS",
    ):
        card_lines.extend(wrap_lines(d, base_line, 26, W - 24 - 60))
    card_h = 70 + len(card_lines) * 36 + 14
    d.rounded_rectangle([24, y, W - 24, y + card_h], radius=18, fill=CARD, outline=EDGE, width=2)
    text(d, (52, y + 40), "AR 애니메이션", 30, TITLE, anchor="lm", bold=True)
    for k, ln in enumerate(card_lines):
        text(d, (52, y + 76 + k * 36), ln, 26, DESC, anchor="la")
    y += card_h

    if toast:
        tw = d.textlength(toast, font=font(30)) + 80
        tx0 = (W - tw) / 2
        ty0 = H - 210
        d.rounded_rectangle([tx0, ty0, tx0 + tw, ty0 + 78], radius=39, fill=TOAST_BG, outline=TOAST_EDGE, width=2)
        d.ellipse([tx0 + 28, ty0 + 28, tx0 + 50, ty0 + 50], fill=ACCENT)
        text(d, (tx0 + 62, ty0 + 39), toast, 30, (210, 255, 225), anchor="lm", bold=True)

    return img


def gray_text(img):
    a = np.asarray(img)
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    return (r > 90) & (r < 180) & (g > 90) & (g < 180) & (b > 90) & (b < 180)


def verify_panel(img, kind, on_map):
    a = np.asarray(img)
    r, g, b = a[..., 0].astype(int), a[..., 1].astype(int), a[..., 2].astype(int)
    light = (r > 200) & (g > 200) & (b > 200)
    # 상단 타이틀·섹션 헤더
    assert light[40:120, 40:300].sum() > 2000, f"{kind}: 설정 타이틀 없음"
    green = (g > 180) & (r < 60) & (b > 60) & (b < 180)
    assert green[180:270, 40:600].sum() > 800, f"{kind}: AR 섹션 헤더 없음"

    # 텍스트가 오른쪽 여백을 넘어 잘리지 않았는지 — 글자 화소가 화면 오른쪽 끝 24px 안에 없어야 한다
    edge_right = light[:, W - 22:].sum() + gray_text(img)[:, W - 22:].sum()
    assert edge_right < 50, f"{kind}: 오른쪽 끝 글자 잘림 의심 ({int(edge_right)} px)"

    # 3개의 AR 스위치 행 — 각 행 카드 안에 밝은 글자와 스위치 색 화소가 있다
    y = 190 + 58 + 110 + 26
    row_h = 190
    for i, row in enumerate(AR_ROWS):
        band = a[y + 10:y + row_h - 10]
        rr, gg, bb = band[..., 0].astype(int), band[..., 1].astype(int), band[..., 2].astype(int)
        assert ((rr > 200) & (gg > 200) & (bb > 200)).sum() > 1500, f"{kind}: {row['id']} 행 제목 없음"
        sw = band[:, W - 52 - 104:W - 52]
        # 스위치 트랙/썸 색
        if on_map[row["id"]]:
            assert ((sw[..., 1].astype(int) > 150) & (sw[..., 0].astype(int) < 80)).sum() > 800, \
                f"{kind}: {row['id']} 스위치 ON 색 없음"
        else:
            assert (sw[..., 0].astype(int) > 150).sum() > 800 and (sw[..., 1].astype(int) < 120).sum() > 400, \
                f"{kind}: {row['id']} 스위치 OFF 색 없음"
        # 스위치 행 안에 설명(회색 글자) 화소
        desc_band = band[row_h - 120:row_h - 10, :W - 100]
        gray = (desc_band[..., 0] > 80) & (desc_band[..., 0] < 160) & (desc_band[..., 1] > 80) & (desc_band[..., 1] < 160)
        assert gray.sum() > 600, f"{kind}: {row['id']} 설명 줄 없음"
        y += row_h + 20

    if kind == "camera_on":
        toast_band = a[H - 220:H - 120]
        assert ((toast_band[..., 1].astype(int) > 110) & (toast_band[..., 0].astype(int) < 90)).sum() > 1500, \
            "camera_on: 권한 허용 토스트 없음"
    return int(green.sum())


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_phone_v4_0.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    p1 = render_settings({"walk": True, "drive": True, "camera": False})
    p2 = render_settings(
        {"walk": True, "drive": True, "camera": True},
        toast="카메라 보조 AR을 켰습니다 — 코너 50m 전방에서만 동작합니다",
    )
    g1 = verify_panel(p1, "camera_off", {"walk": True, "drive": True, "camera": False})
    g2 = verify_panel(p2, "camera_on", {"walk": True, "drive": True, "camera": True})

    sheet = Image.new("RGB", (W * 2 + GAP * 3, H + CAP + GAP * 2), BG)
    d = ImageDraw.Draw(sheet)
    for i, (p, cap) in enumerate([
        (p1, "① 설정 — AR 스위치 3종: 도보 중앙 AR(ON) · 차량 중앙 AR(ON) · 카메라 보조 AR(코너 보정·실험, 기본 OFF)"),
        (p2, "② 카메라 보조 AR ON — 권한 허용 토스트 · 코너 50m 전방 2.5초 간격 · ±12° 보정"),
    ]):
        x = GAP + i * (W + GAP)
        sheet.paste(p, (x, GAP))
        text(d, (x + 6, GAP + H + 18), cap, 24, (190, 196, 200), anchor="la")
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — AR switches 3종(도보 ON·차량 ON·카메라 OFF/ON), green px={g1}/{g2}")


if __name__ == "__main__":
    main()
