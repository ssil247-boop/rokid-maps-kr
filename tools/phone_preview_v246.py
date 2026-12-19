#!/usr/bin/env python3
"""
v4.6 폰 앱 예상화면 — **TMAP 벤치마킹: 지도 경로 이중 리본 + 구조물 진입 배너**.

  ① 내비 중 — `원이시루 터널 진입 280m` 상단 배너, 경로선은 짙은 남색 케이싱(30px) +
     밝은 파랑 코어(17px) 이중 리본 + 흰 방향 화살표(▲)
  ② 내비 중 — `고가도로 진입 200m` 배너 + 과속 경고 한 줄(68 km/h · 제한 50 km/h)

폰 앱은 600m 단속 예고·`띵동~` 과속 경고음을 **음성/소리**로만 내보내므로 화면 캡처에는 글자로 넣지 않는다.

사용: python3 tools/phone_preview_v246.py screenshots/preview_phone_v4_6_main.png
"""
import math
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
ACCENT = (0, 230, 118)
CASING = (8, 37, 74)
CORE = (30, 136, 229)
BANNER_BG = (26, 38, 48)
BANNER_FG = (255, 213, 79)
S = W / 390.0


def dp(v):
    return int(round(v * S))


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v40.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def draw_route(d, route, arrows=True):
    """v4.6 이중 리본 — 짙은 남색 케이싱 + 밝은 파랑 코어 + 흰 화살표(▲)."""
    # 케이싱(넓고 짙은 남색)
    d.line(route, fill=CASING, width=30, joint="curve")
    for (x, y) in route:
        d.ellipse([x - 15, y - 15, x + 15, y + 15], fill=CASING)
    # 코어(밝은 파랑)
    d.line(route, fill=CORE, width=17, joint="curve")
    for (x, y) in route:
        d.ellipse([x - 8.5, y - 8.5, x + 8.5, y + 8.5], fill=CORE)
    if not arrows:
        return
    # 흰 방향 화살표 — 구간을 따라 일정 간격
    for i in range(len(route) - 1):
        x1, y1 = route[i]
        x2, y2 = route[i + 1]
        seg = math.hypot(x2 - x1, y2 - y1)
        n = max(1, int(seg // 230))
        ang = math.degrees(math.atan2(y2 - y1, x2 - x1))
        for k in range(n):
            t = (k + 0.55) / n
            x, y = x1 + (x2 - x1) * t, y1 + (y2 - y1) * t
            rad = math.radians(ang + 90)  # 위쪽(▲)을 진행 방향으로 회전
            pts = []
            for dx, dy in ((0, -12), (-10, 8), (0, 3), (10, 8)):
                rx = dx * math.cos(rad) - dy * math.sin(rad)
                ry = dx * math.sin(rad) + dy * math.cos(rad)
                pts.append((x + rx, y + ry))
            d.polygon(pts, fill=(255, 255, 255))


def render_nav(banner, instruction, distance_text, overspeed=None, dest=(1010, 430)):
    img = Image.new("RGB", (W, H), v38.BG_MAP)
    d = ImageDraw.Draw(img)
    v38.draw_map(d)
    # 경로선 — 내 위치(540,1574)에서 목적지까지
    route = [(540, 1574), (540, 1330), (540, 900), (760, 900), (760, 600), (760, 430), (1010, 430)]
    draw_route(d, route)
    # 목적지 핀
    dx, dy = dest
    d.ellipse([dx - 34, dy - 70, dx + 34, dy - 2], fill=(198, 40, 40))
    d.polygon([(dx - 16, dy - 18), (dx + 16, dy - 18), (dx, dy + 10)], fill=(198, 40, 40))
    d.ellipse([dx - 10, dy - 46, dx + 10, dy - 26], fill=(255, 255, 255))
    v38.draw_user_marker(d, 540, 1574)

    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    od = ImageDraw.Draw(ov)
    # 내비 상단 바
    od.rounded_rectangle([24, 26, W - 24, 26 + dp(150)], radius=dp(18), fill=(16, 20, 24, 225))
    text(od, (48, 44), instruction, 52, (255, 255, 255, 255), bold=True)
    text(od, (48, 108), distance_text, 46, ACCENT + (255,), bold=True)
    # 구조물 진입 배너(v3.9 navGuidanceBanner 와 같은 #1A2630 배경 · #FFD54F 글자)
    by0 = 26 + dp(150) + dp(8)
    od.rounded_rectangle([24, by0, W - 24, by0 + dp(38)], radius=dp(8), fill=BANNER_BG + (240,))
    text(od, (44, by0 + dp(19)), banner, 32, BANNER_FG + (255,), anchor="lm", bold=True)
    # 과속 경고 한 줄
    if overspeed:
        oy = by0 + dp(46)
        od.rounded_rectangle([24, oy, W - 24, oy + dp(38)], radius=dp(8), fill=(80, 18, 18, 255))
        text(od, (44, oy + dp(19)), overspeed, 32, (255, 179, 179, 255), anchor="lm", bold=True)

    out = Image.alpha_composite(img.convert("RGBA"), ov).convert("RGB")
    return out


def verify(p1, p2):
    a1 = np.asarray(p1).astype(int)
    a2 = np.asarray(p2).astype(int)

    def count(a, rgb, tol=10):
        return int(((np.abs(a[..., 0] - rgb[0]) <= tol) & (np.abs(a[..., 1] - rgb[1]) <= tol)
                    & (np.abs(a[..., 2] - rgb[2]) <= tol)).sum())

    casing = count(a1, CASING)
    core = count(a1, CORE)
    amber1 = count(a1, BANNER_FG, 12)
    amber2 = count(a2, BANNER_FG, 12)
    overspeed_px = int(((a2[..., 0] >= 70) & (a2[..., 1] <= 30) & (a2[..., 2] <= 30)).sum())
    white = int(((a1[..., 0] >= 245) & (a1[..., 1] >= 245) & (a1[..., 2] >= 245)).sum())
    assert casing > 12_000, f"케이싱 화소 부족 {casing}"
    assert core > 6_000, f"코어 화소 부족 {core}"
    assert amber1 > 800 and amber2 > 800, f"배너 글자 화소 부족 {amber1}/{amber2}"
    assert white > 5_000, f"흰 화살표·핀 화소 부족 {white}"
    assert overspeed_px > 5_000, f"과속 경고 띠 부족 {overspeed_px}"
    return casing, core, amber1, amber2, white, overspeed_px


def save_sheet(panels, out):
    os.makedirs(os.path.dirname(out), exist_ok=True)
    sheet = Image.new("RGB", (W * len(panels) + GAP * (len(panels) + 1), H + CAP + GAP * 2), BG)
    d = ImageDraw.Draw(sheet)
    for i, (p, cap) in enumerate(panels):
        x = GAP + i * (W + GAP)
        sheet.paste(p, (x, GAP))
        text(d, (x + 6, GAP + H + 18), cap, 24, (190, 196, 200), anchor="la")
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_phone_v4_6_main.png"
    p1 = render_nav("원이시루 터널 진입 280m", "터널 진입", "280m")
    p2 = render_nav("고가도로 진입 200m", "고가도로 진입", "200m",
                    overspeed="과속 주의! 현재 68 km/h · 제한 50 km/h")
    c, core, a1, a2, white, opx = verify(p1, p2)
    save_sheet([
        (p1, "① 내비 중 — `원이시루 터널 진입 280m` 배너 · 경로 이중 리본(남색 케이싱+밝은 코어)+▲"),
        (p2, "② 내비 중 — `고가도로 진입 200m` 배너 · 과속 경고 한 줄 (띵동~ 경고음·600m 예고는 음성/소리)"),
    ], out)
    print(f"pixel check OK — casing px {c}, core px {core}, banner amber px {a1}/{a2}, white px {white}, overspeed band px {opx}")


if __name__ == "__main__":
    main()
