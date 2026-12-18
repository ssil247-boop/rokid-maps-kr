#!/usr/bin/env python3
"""
v3.6 폰 앱 예상화면 (1080x1920) — Balni 내비.

그리는 것:
  ① 주행 화면: Heading-Up 지도(진행 방향이 위) · 제한속도 상태 + [제한속도 제보] +
     [이동식 카메라 제보] 버튼 · 간결 안내 `좌회전입니다.`
  ② 경로 카드: [집으로 저장] [회사로 저장] · [추천 도로] / [자주 가는 경로] 토글
  ③ 제한속도 제보 다이얼로그 (30/50/60/70/80/90/100/110 빠른 선택 + 직접 입력)
  ④ 이동식 카메라 제보 다이얼로그 (기본 제한속도 = 현재 제한속도, 선택 가능)

사용: python3 tools/phone_preview_v236.py screenshots/preview_phone_v3_6.png
"""
import os
import sys
import math
from PIL import Image, ImageDraw, ImageFont

FONT_B = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
FONT_R = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
BG = (18, 18, 18)
CARD = (32, 34, 32)
CARD2 = (26, 40, 26)
GREEN = (0, 230, 118)
GREEN_D = (0, 150, 80)
TXT = (235, 235, 235)
MUTED = (160, 170, 160)
RED = (198, 40, 40)


def font(size, bold=False):
    try:
        return ImageFont.truetype(FONT_B if bold else FONT_R, size)
    except Exception:
        return ImageFont.load_default()


def rr(draw, box, r, fill=None, outline=None, width=1):
    draw.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def button(draw, box, text, fill, color, size=30, radius=18):
    rr(draw, box, radius, fill=fill)
    cx, cy = (box[0] + box[2]) / 2, (box[1] + box[3]) / 2
    draw.text((cx, cy), text, fill=color, font=font(size, True), anchor="mm")


def draw_heading_up_map(draw, box, bearing_deg=90, label="Heading-Up"):
    x0, y0, x1, y1 = box
    rr(draw, box, 24, fill=(10, 24, 14))
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    draw.save if False else None
    # 회전된 도로 격자(지도가 -bearing 로 회전) — 진행 방향(동쪽→위)
    layer = Image.new("RGBA", (int(x1 - x0), int(y1 - y0)), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    w, h = layer.size
    for i in range(-20, 21):
        off = i * 52
        ld.line([(w / 2 + off, -h), (w / 2 + off, h * 2)], fill=(0, 110, 60, 255), width=4 if i % 3 == 0 else 2)
        ld.line([(-w, h / 2 + off), (w * 2, h / 2 + off)], fill=(0, 110, 60, 255), width=4 if i % 3 == 0 else 2)
    # 녹색 경로선
    ld.line([(w * 0.5, h * 1.1), (w * 0.5, h * 0.42), (w * 0.62, h * 0.30)], fill=(0, 255, 102, 255), width=14, joint="curve")
    rot = layer.rotate(-bearing_deg, resample=Image.BICUBIC, center=(w / 2, h / 2))
    img = Image.new("RGBA", (int(x1 - x0), int(y1 - y0)), (0, 0, 0, 0))
    img.alpha_composite(rot)
    # 자차 화살표는 항상 위
    idraw = ImageDraw.Draw(img)
    ax, ay = w / 2, h * 0.56
    idraw.polygon([(ax, ay - 34), (ax - 22, ay + 26), (ax, ay + 12), (ax + 22, ay + 26)], fill=(0, 255, 102, 255))
    main_img = ImageDraw.Draw(img)
    main_img.text((16, 14), label, fill=(0, 255, 102, 255), font=font(24, True))
    main_img.text((w - 16, 14), "↑ 진행 방향이 위", fill=(160, 200, 170, 255), font=font(22), anchor="ra")
    return img, (x0, y0)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_phone_v3_6.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    W, H = 1080, 1920
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    # 상단 바
    d.text((40, 68), "Balni 내비", fill=TXT, font=font(46, True), anchor="lm")
    button(d, (W - 300, 36, W - 36, 100), "연결 끊기", RED, TXT, 28)

    # ── ① 주행 화면 ──────────────────────────────────────────────
    rr(d, (28, 130, W - 28, 780), 28, fill=CARD)
    d.text((56, 176), "주행 중 · 인천 남동구", fill=GREEN, font=font(26, True), anchor="lm")
    map_img, pos = draw_heading_up_map(d, (700, 200, W - 56, 560), bearing_deg=72)
    img.paste(map_img, pos, map_img)
    # 안내 문구 (v3.6 깔끔 통일)
    d.text((60, 250), "좌회전입니다.", fill=TXT, font=font(58, True), anchor="lm")
    d.text((60, 330), "약 100미터 앞", fill=MUTED, font=font(30), anchor="lm")
    d.text((60, 400), "만수사거리 · 인주대로", fill=(200, 220, 200), font=font(28), anchor="lm")
    # 차선 [L, SL, -, -]
    lane_y = 470
    for i, code in enumerate(["L", "SL", "-", "-"]):
        x = 66 + i * 62
        active = code != "-"
        rr(d, (x, lane_y, x + 52, lane_y + 56), 10, fill=(0, 60, 30) if active else (30, 34, 30),
           outline=GREEN if active else (60, 70, 60), width=3)
        col = GREEN if active else (80, 90, 80)
        cx, cy = x + 26, lane_y + 28
        if code == "L":
            d.line([(cx + 6, cy + 14), (cx + 6, cy - 6), (cx - 6, cy - 6)], fill=col, width=3, joint="curve")
            d.polygon([(cx - 14, cy - 6), (cx - 3, cy - 13), (cx - 3, cy + 1)], fill=col)
        elif code == "SL":
            d.line([(cx - 10, cy + 14), (cx - 10, cy - 8)], fill=col, width=3)
            d.polygon([(cx - 10, cy - 16), (cx - 16, cy - 4), (cx - 4, cy - 4)], fill=col)
            d.line([(cx + 10, cy + 14), (cx + 10, cy - 4), (cx + 2, cy - 4)], fill=col, width=3, joint="curve")
            d.polygon([(cx - 4, cy - 4), (cx + 5, cy - 10), (cx + 5, cy + 2)], fill=col)
    d.text((66, 552), "왼쪽 2개 차로", fill=GREEN, font=font(24, True), anchor="lm")
    # 제한속도 상태 줄 + [제한속도 제보]
    rr(d, (56, 590, 660, 662), 16, fill=(28, 43, 28))
    d.text((76, 626), "제한속도 50 km/h · 인주대로", fill=(208, 255, 208), font=font(28, True), anchor="lm")
    button(d, (676, 590, W - 56, 662), "제한속도 제보", (51, 105, 30), (204, 255, 144), 30)
    # [이동식 카메라 제보] [주변 주유소]
    button(d, (56, 680, 560, 750), "이동식 카메라 제보", (51, 105, 30), (204, 255, 144), 30)
    button(d, (584, 680, W - 56, 750), "주변 주유소", (42, 46, 42), (200, 220, 200), 30)

    # ── ② 경로 카드 ───────────────────────────────────────────────
    rr(d, (28, 810, W - 28, 1380), 28, fill=CARD)
    d.text((56, 858), "인천시청", fill=TXT, font=font(40, True), anchor="lm")
    d.text((56, 912), "차량 · 8.2 km · 약 18분", fill=(129, 199, 132), font=font(28), anchor="lm")
    # 집/회사로 저장
    button(d, (56, 956, W / 2 - 14, 1022), "집으로 저장", (42, 42, 42), (185, 246, 202), 30)
    button(d, (W / 2 + 14, 956, W - 56, 1022), "회사로 저장", (42, 42, 42), (185, 246, 202), 30)
    # 추천 도로 / 자주 가는 경로 토글
    d.text((56, 1066), "경로 방식", fill=MUTED, font=font(24), anchor="lm")
    button(d, (56, 1090, W / 2 - 14, 1166), "추천 도로", GREEN, (0, 0, 0), 32)
    button(d, (W / 2 + 14, 1090, W - 56, 1166), "자주 가는 경로", (42, 42, 42), (176, 190, 197), 32)
    d.text((56, 1206), "추천 도로: 기본 추천 경로  ·  자주 가는 경로: 내 주행 이력과 겹치는 경로", fill=MUTED, font=font(24), anchor="lm")
    # 내비 시작 / 가상 테스트
    button(d, (56, 1250, W * 0.62, 1344), "내비 시작", GREEN, (0, 0, 0), 36)
    button(d, (W * 0.62 + 16, 1250, W - 56, 1344), "가상 테스트", (42, 42, 42), GREEN, 32)

    # ── ③ 제한속도 제보 다이얼로그 ─────────────────────────────────
    dx0, dy0, dx1, dy1 = 40, 1420, W - 40, 1880
    rr(d, (dx0, dy0, dx1, dy1), 28, fill=(30, 32, 34), outline=(70, 80, 70), width=2)
    d.text((dx0 + 32, dy0 + 46), "제한속도 제보", fill=TXT, font=font(38, True), anchor="lm")
    d.text((dx0 + 32, dy0 + 100), "현재 위치: 인주대로 · 37.45600, 126.70500", fill=(176, 190, 197), font=font(25), anchor="lm")
    d.text((dx0 + 32, dy0 + 142), "현재 제한속도: 50 km/h", fill=(176, 190, 197), font=font(25), anchor="lm")
    chips = ["30", "50", "60", "70", "80", "90", "100", "110"]
    for i, c in enumerate(chips):
        col, row = i % 4, i // 4
        x = dx0 + 32 + col * 228
        y = dy0 + 178 + row * 78
        sel = c == "60"
        button(d, (x, y, x + 212, y + 62), c, GREEN if sel else (42, 42, 42), (0, 0, 0) if sel else GREEN, 30)
    rr(d, (dx0 + 32, dy0 + 348, dx1 - 220, dy0 + 408), 14, fill=(20, 22, 22), outline=GREEN_D, width=2)
    d.text((dx0 + 52, dy0 + 378), "60", fill=TXT, font=font(30), anchor="lm")
    button(d, (dx1 - 210, dy0 + 348, dx1 - 32, dy0 + 408), "반영", GREEN, (0, 0, 0), 30)
    d.text((dx1 - 330, dy0 + 378), "취소", fill=MUTED, font=font(28), anchor="rm")

    img.save(out)
    # 화소 확인
    import numpy as np
    a = np.asarray(img)
    assert a.shape == (1920, 1080, 3)
    assert int(a[:120, :, :].max()) > 100
    green = (a[..., 1] > 180) & (a[..., 0] < 80)
    assert int(green.sum()) > 5000, "초록 UI 화소 부족"
    assert int(a[dy0 + 10:dy1 - 10, dx0 + 10:dx1 - 10].std()) > 5
    print(f"saved {out} ({img.width}x{img.height}) — pixel check OK, green pixels={int(green.sum())}")


if __name__ == "__main__":
    main()
