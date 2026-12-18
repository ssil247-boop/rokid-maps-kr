#!/usr/bin/env python3
"""
v3.8 폰 앱 예상화면 (1080x1920 두 장면) — **전면 지도 내비 + 도보 근접 줌·점선 경로·하단 진행 바**.

네이버 지도 도보 안내 화면(사용자 첨부)의 구성을 본떠 그린 예상도:
  ① 도보 안내 중 — 근접 줌 18.8, 지도가 화면 전체(약 85% 이상), 위 1~2줄 안내 바 + 아래 콤팩트 진행 바
     · 도보 경로는 파란 원형 도트 점선(•••)
     · 내 위치(방향 화살표/콘)는 화면 가운데보다 32% 아래(≈82% 높이)
     · 하단: `수산물회센타까지 걷기` + `🚶 ——— ▶` 진행 바·현재 위치 마커
  ② 대중교통(72번 버스) 안내 중 — 주행 줌 16.5, 버스 구간은 굵은 파란 실선 + 방향 화살표(▲▲▲),
     첫 도보 구간은 점선(•••)
     · 하단: `72번 버스 이동 중` + `현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 2정류장 남음`
     · `🚶 ——— 🚌 ——— ▶` 진행 바·현재 위치 마커(버스 구간)

사용: python3 tools/phone_preview_v238.py screenshots/preview_phone_v3_8.png
"""
import math
import os
import random
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

FONT = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
W, H = 1080, 1920
GAP, CAP = 28, 64

BG_MAP = (238, 241, 244)
BUILDINGS = [(243, 233, 220), (239, 229, 215), (246, 238, 227), (236, 230, 220)]
ROAD_EDGE = (214, 219, 225)
ROAD_WHITE = (255, 255, 255)
ARTERIAL = (247, 178, 103)
BAR_BG = (14, 20, 16)
BAR_EDGE = (52, 66, 58)
TXT = (245, 247, 250)
MUTED = (199, 210, 218)
WALK_BLUE = (31, 115, 255)
TRANSIT_BLUE = (21, 101, 192)
LABEL_BLUE = (125, 169, 255)
NODE_BLUE = (41, 121, 255)
NODE_DONE = (28, 79, 168)
NODE_FUTURE = (38, 42, 48)
TRACK = (74, 80, 88)


def font(size):
    try:
        return ImageFont.truetype(FONT, int(size))
    except Exception:
        return ImageFont.load_default()


def text(d, xy, s, size, fill, anchor="la", bold=False):
    d.text(xy, s, font=font(size), fill=fill, anchor=anchor,
           stroke_width=1 if bold else 0, stroke_fill=fill)


def dist_seg(px, py, x1, y1, x2, y2):
    dx, dy = x2 - x1, y2 - y1
    if dx == 0 and dy == 0:
        return math.hypot(px - x1, py - y1)
    t = max(0.0, min(1.0, ((px - x1) * dx + (py - y1) * dy) / (dx * dx + dy * dy)))
    return math.hypot(px - (x1 + t * dx), py - (y1 + t * dy))


def draw_map(d):
    d.rectangle([0, 0, W, H], fill=BG_MAP)
    # 도로 목록 — (x1,y1,x2,y2,폭,색)
    roads = [
        (110, 0, 110, H, 92, ARTERIAL),          # 왼쪽 간선도로(주황)
        (540, 0, 540, H, 68, ROAD_WHITE),        # 가운데 세로 도로
        (760, 0, 760, H, 54, ROAD_WHITE),        # 오른쪽 세로 도로
        (0, 430, W, 430, 60, ROAD_WHITE),        # 가로 도로
        (0, 900, W, 900, 62, ROAD_WHITE),        # 가로 도로
        (0, 1330, W, 1330, 56, ROAD_WHITE),      # 가로 도로
        (250, 170, 1010, 720, 54, ROAD_WHITE),   # 대각선 도로
        (600, 1620, 1080, 1400, 46, ROAD_WHITE), # 아래쪽 사선
    ]
    rnd = random.Random(38)
    # 건물 블록
    for gx in range(30, W - 90, 112):
        for gy in range(30, H - 100, 122):
            cx, cy = gx + 40, gy + 46
            keep = True
            for (x1, y1, x2, y2, rw, _) in roads:
                if dist_seg(cx, cy, x1, y1, x2, y2) < rw / 2 + 52:
                    keep = False
                    break
            if not keep:
                continue
            bw = rnd.choice([68, 78, 88])
            bh = rnd.choice([62, 74, 84])
            d.rounded_rectangle([gx, gy, gx + bw, gy + bh], radius=5,
                                fill=rnd.choice(BUILDINGS), outline=(222, 212, 198))
    # 도로 테두리 + 채움
    for (x1, y1, x2, y2, rw, col) in roads:
        if rw >= 80:
            continue
        d.line([x1, y1, x2, y2], fill=ROAD_EDGE, width=rw + 8)
        d.line([x1, y1, x2, y2], fill=col, width=rw)
    for (x1, y1, x2, y2, rw, col) in roads:
        if rw < 80:
            continue
        d.line([x1, y1, x2, y2], fill=(226, 182, 140), width=rw + 8)
        d.line([x1, y1, x2, y2], fill=col, width=rw)
        d.line([x1, y1, x2, y2], fill=(252, 214, 170), width=16)
    # 주요 지점 이름
    pois = [
        (330, 330, "경인교대역입구"), (650, 520, "카페"), (820, 980, "분식"),
        (425, 640, "약국"), (690, 1370, "베이커리"), (360, 1120, "편의점"),
        (835, 600, "고기집"), (300, 1490, "세탁"), (880, 1220, "문구점"),
    ]
    for (x, y, name) in pois:
        d.ellipse([x - 34, y - 12, x - 10, y + 12], fill=(240, 204, 188))
        text(d, (x - 22, y), "·", 22, (190, 120, 100), anchor="mm", bold=True)
        text(d, (x + 2, y), name, 24, (70, 74, 82), anchor="lm")


def polyline_points(pts, spacing, offset=0.5):
    out = []
    acc = 0.0
    nxt = spacing * offset
    for i in range(len(pts) - 1):
        ax, ay = pts[i]
        bx, by = pts[i + 1]
        seg = math.hypot(bx - ax, by - ay)
        if seg <= 1e-6:
            continue
        while nxt <= acc + seg:
            t = (nxt - acc) / seg
            out.append((ax + (bx - ax) * t, ay + (by - ay) * t, math.atan2(by - ay, bx - ax)))
            nxt += spacing
        acc += seg
    return out


def polyline_smooth(d, pts, color, width, radius=16):
    d.line(pts, fill=color, width=width, joint="curve")
    # 반올림 이음매 보강
    for (x, y) in pts:
        d.ellipse([x - width / 2, y - width / 2, x + width / 2, y + width / 2], fill=color)


def draw_route_dots(d, pts, radius=12, spacing=48):
    for (x, y, _b) in polyline_points(pts, spacing, offset=0.4):
        d.ellipse([x - radius, y - radius, x + radius, y + radius], fill=WALK_BLUE)
        d.ellipse([x - radius + 3, y - radius + 3, x + radius - 3, y + radius - 3],
                  fill=(70, 140, 255))


def draw_route_solid_arrows(d, pts, width=28, spacing=170):
    polyline_smooth(d, pts, TRANSIT_BLUE, width, radius=18)
    for (x, y, ang) in polyline_points(pts, spacing, offset=0.55):
        # 진행 방향을 향한 흰 삼각형(▲)
        L, Wd = 22, 15
        fwd = (math.cos(ang), math.sin(ang))
        rgt = (-math.sin(ang), math.cos(ang))
        tip = (x + fwd[0] * L, y + fwd[1] * L)
        b1 = (x - fwd[0] * L * 0.6 + rgt[0] * Wd, y - fwd[1] * L * 0.6 + rgt[1] * Wd)
        b2 = (x - fwd[0] * L * 0.6 - rgt[0] * Wd, y - fwd[1] * L * 0.6 - rgt[1] * Wd)
        d.polygon([tip, b1, b2], fill=(255, 255, 255))


def draw_user_marker(d, x, y):
    # 흰 테두리 + 파란 원 + 위를 향한 흰 화살표(콘)
    d.ellipse([x - 48, y - 48, x + 48, y + 48], fill=(255, 255, 255))
    d.ellipse([x - 40, y - 40, x + 40, y + 40], fill=NODE_BLUE)
    d.polygon([(x, y - 30), (x + 20, y + 20), (x, y + 8), (x - 20, y + 20)], fill=(255, 255, 255))


def draw_bus_stop(d, x, y):
    d.ellipse([x - 26, y - 26, x + 26, y + 26], fill=(255, 255, 255), outline=TRANSIT_BLUE, width=4)
    # 작은 버스 도형
    d.rounded_rectangle([x - 12, y - 13, x + 12, y + 8], radius=4, outline=TRANSIT_BLUE, width=3)
    d.line([x - 11, y - 2, x + 11, y - 2], fill=TRANSIT_BLUE, width=3)
    d.ellipse([x - 9, y + 7, x - 3, y + 13], fill=TRANSIT_BLUE)
    d.ellipse([x + 3, y + 7, x + 9, y + 13], fill=TRANSIT_BLUE)


def draw_top_bar(d, line1, line2):
    d.rounded_rectangle([22, 22, W - 22, 208], radius=30, fill=BAR_BG, outline=BAR_EDGE, width=2)
    text(d, (52, 76), line1, 44, TXT, anchor="lm", bold=True)
    text(d, (52, 148), line2, 32, (140, 233, 154), anchor="lm")
    d.rounded_rectangle([W - 148, 42, W - 46, 106], radius=16, fill=(198, 40, 40))
    text(d, (W - 97, 74), "종료", 28, (255, 255, 255), anchor="mm", bold=True)


def draw_bottom_bar(d, label, detail, icons, active, frac):
    top = 1640
    d.rounded_rectangle([22, top, W - 22, H - 22], radius=30, fill=BAR_BG, outline=BAR_EDGE, width=2)
    text(d, (56, top + 52), label, 40, LABEL_BLUE, anchor="lm", bold=True)
    text(d, (56, top + 104), detail, 26, MUTED, anchor="lm")
    bar_y = top + 182
    x0, x1 = 104, W - 104
    d.line([x0, bar_y, x1, bar_y], fill=TRACK, width=10)
    fx = x0 + (x1 - x0) * frac
    d.line([x0, bar_y, fx, bar_y], fill=NODE_BLUE, width=10)
    n = len(icons)
    step = (x1 - x0) / (n - 1) if n > 1 else 0
    for i, ic in enumerate(icons):
        cx = x0 + step * i
        if i == active:
            col = NODE_BLUE
        elif i < active:
            col = NODE_DONE
        else:
            col = NODE_FUTURE
        d.ellipse([cx - 30, bar_y - 30, cx + 30, bar_y + 30], fill=col)
        ic_col = (255, 255, 255) if i <= active else (138, 144, 153)
        draw_icon(d, ic, cx, bar_y, ic_col)
    # 현재 위치 마커
    d.ellipse([fx - 19, bar_y - 19, fx + 19, bar_y + 19], fill=(255, 255, 255))
    d.ellipse([fx - 12, bar_y - 12, fx + 12, bar_y + 12], fill=NODE_BLUE)


def draw_icon(d, ic, cx, cy, col):
    s = 1.55
    w = max(2, int(round(1.8 * s)))
    if ic == "walk":
        d.ellipse([cx - 1.9 * s, cy - 8.2 * s, cx + 1.9 * s, cy - 4.4 * s], fill=col)
        d.line([(cx, cy - 3.6 * s), (cx - 0.4 * s, cy + 1.2 * s)], fill=col, width=w)
        d.line([(cx - 0.2 * s, cy - 2.2 * s), (cx + 3.6 * s, cy - 0.2 * s)], fill=col, width=w)
        d.line([(cx - 0.4 * s, cy + 1.2 * s), (cx - 3.2 * s, cy + 5.6 * s)], fill=col, width=w)
        d.line([(cx - 0.4 * s, cy + 1.2 * s), (cx + 2.6 * s, cy + 5.2 * s)], fill=col, width=w)
    elif ic == "bus":
        d.rounded_rectangle([cx - 5.6 * s, cy - 5.2 * s, cx + 5.6 * s, cy + 3.6 * s], radius=int(1.6 * s),
                            outline=col, width=w)
        d.line([(cx - 5.2 * s, cy - 0.8 * s), (cx + 5.2 * s, cy - 0.8 * s)], fill=col, width=w)
        d.ellipse([cx - 4.4 * s, cy + 3.0 * s, cx - 1.6 * s, cy + 5.8 * s], fill=col)
        d.ellipse([cx + 1.6 * s, cy + 3.0 * s, cx + 4.4 * s, cy + 5.8 * s], fill=col)
    elif ic == "arrive":
        d.polygon([(cx - 4.3 * s, cy - 7.1 * s), (cx + 7.1 * s, cy), (cx - 4.3 * s, cy + 7.1 * s)], fill=col)
    else:
        d.ellipse([cx - 8, cy - 8, cx + 8, cy + 8], outline=col, width=w)


def render_screen(kind):
    img = Image.new("RGB", (W, H), BG_MAP)
    d = ImageDraw.Draw(img)
    draw_map(d)
    if kind == "walk":
        route = [(540, 1574), (540, 1400), (540, 1180), (540, 1000), (620, 920), (760, 900), (760, 760)]
        draw_route_dots(d, route, radius=12, spacing=48)
        draw_user_marker(d, 540, 1574)
        draw_top_bar(d, "직진 80m 후 우회전", "수산물회센타까지 120m")
        draw_bottom_bar(d, "수산물회센타까지 걷기", "남은 거리 120m",
                        ["walk", "arrive"], active=0, frac=0.62)
    else:
        # 첫 도보 구간(점선) → 정류장 → 버스 구간(굵은 실선 + 방향 화살표)
        walk_part = [(540, 1574), (540, 1500), (540, 1452)]
        draw_route_dots(d, walk_part, radius=12, spacing=46)
        bus_part = [(540, 1452), (540, 1140), (540, 900), (540, 430), (760, 430), (1010, 430)]
        draw_route_solid_arrows(d, bus_part, width=28, spacing=165)
        draw_bus_stop(d, 540, 1452)
        draw_user_marker(d, 540, 1574)
        draw_top_bar(d, "72번 버스 탑승 중", "다음 정류장 남동구청 · 하차까지 2정류장")
        draw_bottom_bar(d, "72번 버스 이동 중",
                        "현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 2정류장 남음",
                        ["walk", "bus", "arrive"], active=1, frac=0.47)
    return img


def run_lengths(mask):
    """1D bool 배열의 연속 True 길이 목록."""
    runs = []
    cur = 0
    for v in mask:
        if v:
            cur += 1
        elif cur:
            runs.append(cur)
            cur = 0
    if cur:
        runs.append(cur)
    return runs


def verify(panel, kind):
    a = np.asarray(panel)
    r, g, b = a[..., 0].astype(int), a[..., 1].astype(int), a[..., 2].astype(int)
    # 1) 지도가 화면 대부분 — 밝은 지도 화소 비율(상단·하단 바 제외한 영역에서)
    light = (r > 200) & (g > 190) & (b > 180)
    dark = (r < 40) & (g < 45) & (b < 40)
    assert light.mean() > 0.65, f"{kind}: 지도(밝은 화소) 비율 {light.mean():.2f} < 0.65"
    # 상단 바(22..208)와 하단 바(1640..1898)에 어두운 바탕이 있어야 한다
    assert dark[40:190, 60:W - 60].mean() > 0.5, f"{kind}: 상단 안내 바 없음"
    assert dark[1660:H - 50, 60:W - 60].mean() > 0.4, f"{kind}: 하단 진행 바 없음"
    # 2) 파란 경로 화소
    blue = (b > 180) & (r < 90) & (g < 160)
    assert blue[220:1600, :].sum() > 1500, f"{kind}: 파란 경로 화소 부족 {int(blue[220:1600,:].sum())}"
    # 3) 내 위치 마커가 화면 가운데보다 32% 아래(≈82% 높이)에 있다
    cy = 1574
    box = blue[cy - 50:cy + 50, 540 - 50:540 + 50]
    assert box.sum() > 1500, f"{kind}: 내 위치 마커가 오프셋 위치에 없다"
    white = (r > 240) & (g > 240) & (b > 240)
    assert white[cy - 44:cy + 44, 540 - 44:540 + 44].sum() > 800, f"{kind}: 내 위치 마커 흰 테두리/콘 없음"
    # 4) 점선 vs 실선
    if kind == "walk":
        col = blue[1000:1460, 535:546].any(axis=1)
        runs = run_lengths(col)
        assert len(runs) >= 4, f"도보 점선 구간 수 {len(runs)} (<4)"
        assert max(runs) <= 48, f"도보 경로가 점선이 아니다 — 최장 연속 {max(runs)}px"
        gaps = []
        gap = 0
        for v in col:
            if not v:
                gap += 1
            else:
                if gap: gaps.append(gap)
                gap = 0
        assert gaps and max(gaps) >= 12, f"도보 점선 사이 간격이 없다 {gaps[:8]}"
        print(f"[walk] 점선 run 수={len(runs)}, 최장 run={max(runs)}px, 최대 간격={max(gaps)}px")
    else:
        col = blue[1000:1400, 530:551].all(axis=1)
        runs = run_lengths(col)
        # 방향 화살표가 실선을 주기적으로 덮어 연속 구간이 끊긴다 — 화살표 사이 최소 100px 이상은 꽉 차 있어야 한다
        assert max(runs) >= 110, f"버스 경로가 굵은 실선이 아니다 — 최장 연속 {max(runs) if runs else 0}px"
        # 흰 방향 화살표(▲)가 실선 위에 있다
        stripe = white[440:1390, 500:580].sum()
        assert stripe > 2000, f"방향 화살표 화소 부족 {int(stripe)}"
        print(f"[transit] 실선 최장 run={max(runs)}px, 화살표 흰 화소={int(stripe)}")
    # 5) 진행 바 — 파란 노드·마커 화소
    node_blue = (b > 200) & (r < 80) & (g > 80) & (g < 160)
    assert node_blue[1760:1860, 60:W - 60].sum() > 2500, f"{kind}: 진행 바 파란 노드/마커 없음"
    return float(light.mean())


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_phone_v3_8.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    p1 = render_screen("walk")
    p2 = render_screen("transit")
    l1 = verify(p1, "walk")
    l2 = verify(p2, "transit")

    cap_h = CAP
    sheet = Image.new("RGB", (W * 2 + GAP * 3, H + cap_h + GAP * 2), (18, 18, 18))
    d = ImageDraw.Draw(sheet)
    for i, (p, cap) in enumerate([
        (p1, "① 도보 안내 — 근접 줌 18.8 · 점선 경로(•••) · 내 위치 32% 아래 · 하단 진행 바"),
        (p2, "② 72번 버스 안내 — 주행 줌 16.5 · 도보 점선 + 버스 실선·방향 화살표 · 하단 진행 바"),
    ]):
        x = GAP + i * (W + GAP)
        sheet.paste(p, (x, GAP))
        text(d, (x + 4, GAP + H + 12), cap, 30, (190, 196, 200), anchor="la")
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — 지도 화소 비율 walk={l1:.2f} transit={l2:.2f}, 상·하단 바·경로·마커·진행 바 확인")


if __name__ == "__main__":
    main()
