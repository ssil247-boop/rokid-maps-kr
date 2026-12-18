#!/usr/bin/env python3
"""
v3.9 폰 앱 예상화면 (1080x1920 두 장면) — **전면 지도 + 상단 배너 + 지도 위 제보 버튼**.

v3.8 폰 예상화면(`phone_preview_v238.py`)의 전면 지도·도보 점선/실선 경로·하단 진행 바를 그대로 쓰고,
v3.9 에서 바뀐 상단 바를 얹는다:
  · 상단 배너(navGuidanceBanner): 구간단속 남은 거리·톨게이트 예상 요금·도로표지판 주의·주차장/건물 내
  · 지도 위 제보 버튼 3개: [음성 제보] [카메라 제보] [속도 제보] — 전면 지도에서도 바로 탭
  · 왼쪽 아래 각도: ① 도보 안내, ② 차량 주행(구간단속 배너)

사용: python3 tools/phone_preview_v239.py screenshots/preview_phone_v3_9.png
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import phone_preview_v238 as v38  # noqa: E402

W, H = v38.W, v38.H
GAP, CAP = v38.GAP, v38.CAP
BAR_BG = v38.BAR_BG
BAR_EDGE = v38.BAR_EDGE
TXT = v38.TXT
MUTED = v38.MUTED


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v38.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def draw_mic_icon(d, cx, cy, col):
    d.rounded_rectangle([cx - 5, cy - 13, cx + 5, cy + 1], radius=5, outline=col, width=3)
    d.arc([cx - 10, cy - 6, cx + 10, cy + 8], start=0, end=180, fill=col, width=3)
    d.line([cx, cy + 8, cx, cy + 14], fill=col, width=3)
    d.line([cx - 6, cy + 14, cx + 6, cy + 14], fill=col, width=3)


def draw_camera_icon(d, cx, cy, col):
    d.rounded_rectangle([cx - 13, cy - 8, cx + 13, cy + 10], radius=4, outline=col, width=3)
    d.ellipse([cx - 5, cy - 4, cx + 5, cy + 6], outline=col, width=3)
    d.rectangle([cx - 5, cy - 12, cx + 5, cy - 8], outline=col, width=3)


def draw_speed_icon(d, cx, cy, col):
    d.ellipse([cx - 13, cy - 13, cx + 13, cy + 13], outline=col, width=3)
    d.ellipse([cx - 9, cy - 9, cx + 9, cy + 9], outline=col, width=2)
    text(d, (cx, cy), "!", 18, col, anchor="mm", bold=True)


def draw_top_bar_v39(d, line1, line2, banner=None, banner_y=None):
    """상단 1~2줄 안내 바 + v3.9 배너 + 지도 위 제보 버튼 3개."""
    bar_h = 332 if banner else (332 - 64)
    d.rounded_rectangle([22, 22, W - 22, bar_h], radius=30, fill=BAR_BG, outline=BAR_EDGE, width=2)
    text(d, (52, 76), line1, 44, TXT, anchor="lm", bold=True)
    text(d, (52, 138), line2, 30, (140, 233, 154), anchor="lm")
    d.rounded_rectangle([W - 148, 42, W - 46, 106], radius=16, fill=(198, 40, 40))
    text(d, (W - 97, 74), "종료", 28, (255, 255, 255), anchor="mm", bold=True)

    y = 176
    if banner:
        by0, by1 = y, y + 62
        d.rounded_rectangle([44, by0, W - 44, by1], radius=14, fill=(26, 38, 48), outline=(70, 96, 110), width=2)
        # 배너 아이콘(작은 경고 삼각형)
        tx, ty = 76, (by0 + by1) / 2
        d.polygon([(tx, ty - 14), (tx - 15, ty + 12), (tx + 15, ty + 12)], outline=(255, 213, 79), fill=(26, 38, 48))
        d.line([(tx, ty - 13), (tx - 14, ty + 11)], fill=(255, 213, 79), width=2)
        d.line([(tx, ty - 13), (tx + 14, ty + 11)], fill=(255, 213, 79), width=2)
        d.line([(tx - 14, ty + 11), (tx + 14, ty + 11)], fill=(255, 213, 79), width=2)
        text(d, (tx, ty + 1), "!", 18, (255, 213, 79), anchor="mm", bold=True)
        text(d, (104, (by0 + by1) / 2), banner, 26, (255, 213, 79), anchor="lm", bold=True)
        y = by1 + 14

    # 지도 위 제보 버튼 3개 — 오른쪽 정렬 (음성 / 카메라 / 속도)
    bh = 54
    items = [
        ("음성 제보", draw_mic_icon, (27, 94, 32), (185, 246, 202)),
        ("카메라 제보", draw_camera_icon, (55, 71, 79), (255, 204, 128)),
        ("속도 제보", draw_speed_icon, (51, 105, 30), (204, 255, 144)),
    ]
    widths = [170, 196, 170]
    total = sum(widths) + 12 * (len(widths) - 1)
    x = W - 44 - total
    for (label, icon, bg, fg), bw in zip(items, widths):
        d.rounded_rectangle([x, y, x + bw, y + bh], radius=14, fill=bg, outline=(90, 110, 96), width=1)
        icon(d, x + 30, y + bh / 2, fg)
        text(d, (x + 52, y + bh / 2), label, 24, fg, anchor="lm", bold=True)
        x += bw + 12


def render_walk():
    img = Image.new("RGB", (W, H), v38.BG_MAP)
    d = ImageDraw.Draw(img)
    v38.draw_map(d)
    route = [(540, 1574), (540, 1400), (540, 1180), (540, 1000), (620, 920), (760, 900), (760, 760)]
    v38.draw_route_dots(d, route, radius=12, spacing=48)
    v38.draw_user_marker(d, 540, 1574)
    # v3.9: 상단 바 + 지도 위 제보 버튼 3개 (도보에는 배너 없음)
    draw_top_bar_v39(d, "직진 80m 후 우회전", "수산물회센타까지 80m", banner=None)
    v38.draw_bottom_bar(d, "수산물회센타까지 걷기", "남은 거리 80m",
                        ["walk", "arrive"], active=0, frac=0.68)
    return img


def render_drive():
    img = Image.new("RGB", (W, H), v38.BG_MAP)
    d = ImageDraw.Draw(img)
    v38.draw_map(d)
    # 차량 경로 — 도보 점선(출발) 없이 얇은 파란 진행선 대신 굵은 실선 + 방향 화살표
    route = [(540, 1574), (540, 1200), (540, 820), (760, 560), (1010, 480)]
    v38.draw_route_solid_arrows(d, route, width=28, spacing=170)
    v38.draw_user_marker(d, 540, 1574)
    # v3.9: 상단 배너 — 구간단속 남은 거리(실시간) + 지도 위 제보 버튼 3개
    draw_top_bar_v39(
        d, "직진", "경인고속도로 · 420m",
        banner="구간단속 1.2km 남음 · 제한 80km/h · 평균 76km/h"
    )
    return img


def verify_v39(panel, kind):
    a = np.asarray(panel)
    r, g, b = a[..., 0].astype(int), a[..., 1].astype(int), a[..., 2].astype(int)
    light = (r > 200) & (g > 190) & (b > 180)
    dark = (r < 40) & (g < 45) & (b < 40)
    # 지도가 여전히 화면 대부분
    assert light[360:1600, :].mean() > 0.60, f"{kind}: 지도 비율 {light[360:1600,:].mean():.2f}"
    # 상단 바(안내 + 제보 버튼) 어두운 바탕
    assert dark[30:250, 60:W - 60].mean() > 0.5, f"{kind}: 상단 안내 바 없음"
    # 제보 버튼 3개 — 버튼 영역(아래쪽 오른쪽 줄)에 색 있는 픽셀
    btn_band = a[268:334, 300:W - 30, :]
    assert int(btn_band.max()) > 120, f"{kind}: 지도 위 제보 버튼 없음"
    # 파란 경로 화소
    blue = (b > 180) & (r < 90) & (g < 160)
    assert blue[360:1600, :].sum() > 1200, f"{kind}: 파란 경로 화소 부족"
    if kind == "walk":
        col = blue[1000:1460, 535:546].any(axis=1)
        runs = v38.run_lengths(col)
        assert len(runs) >= 4 and max(runs) <= 48, f"도보 점선 이상 {runs[:5]}"
    else:
        # 배너 줄(노란 글씨)이 상단 바 안에 있다
        amber = (r > 200) & (g > 180) & (b < 120)
        assert amber[180:250, 40:W - 40].sum() > 800, "차량: 구간단속 배너 노란 글씨 없음"
        stripe = (r > 240) & (g > 240) & (b > 240)
        assert stripe[450:1400, 490:590].sum() > 1500, "차량: 방향 화살표 화소 부족"
    return float(light[360:1600, :].mean())


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_phone_v3_9.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    p1 = render_walk()
    p2 = render_drive()
    l1 = verify_v39(p1, "walk")
    l2 = verify_v39(p2, "drive")

    sheet = Image.new("RGB", (W * 2 + GAP * 3, H + CAP + GAP * 2), (18, 18, 18))
    d = ImageDraw.Draw(sheet)
    for i, (p, cap) in enumerate([
        (p1, "① 도보 — 제보 버튼(음성·카메라·속도) · 점선 경로 · 하단 진행 바"),
        (p2, "② 차량 — 상단 배너(구간단속 1.2km 남음 · 제한 80) + 제보 버튼 3개"),
    ]):
        x = GAP + i * (W + GAP)
        sheet.paste(p, (x, GAP))
        text(d, (x + 4, GAP + H + 16), cap, 25, (190, 196, 200), anchor="la")
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — map light ratio walk={l1:.2f} drive={l2:.2f}, 제보 버튼·배너·경로 확인")


if __name__ == "__main__":
    main()
