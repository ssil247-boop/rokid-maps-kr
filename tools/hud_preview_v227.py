#!/usr/bin/env python3
"""
v2.27 안경 HUD 예상화면 렌더러 (480x640).

HudView.kt / HudRenderPolicy.kt / OutlineFilter.kt 의 v2.27 규칙을 같은 상수로 재현한다:
  - 기본 지도(도로·건물)는 **저대비 2단 톤**: 간선 140, 골목/보조 88 (경로선만 255)
  - 경로선·차량 화살표·다음 회전만 고대비
  - 고속도로 구간은 상단에 `고속도로` 테두리 배지, IC/JC 집중 확대는 2배만
  - 자차 화살표는 안내 방향(좌/우)과 같은 쪽으로 꺾인다

사용:
  python3 tools/hud_preview_v227.py screenshots/preview_glasses_v2_27.png
"""
import io
import math
import os
import sys
import urllib.request

import numpy as np
from PIL import Image, ImageDraw, ImageFont

TILE = 256
STATUS_BAR_Y = 60
CONTENT_TOP = 66
GUIDANCE_BAND = 0.30
ACCENT = (0, 255, 102)
DIM_MAJOR = (0, 132, 56)     # 간선 도로 (OutlineFilter ROAD_LINE_VALUE_MAJOR)
DIM_MINOR = (0, 62, 28)      # 골목·보조 도로 (ROAD_LINE_VALUE_MINOR) — 아주 은은하게
BODY = (0, 204, 0)
DIM_TEXT = (0, 136, 0)
FONT = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
FONT_B = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Bold.ttf"
FONT_B2 = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"


def font(size, bold=False):
    for p in ([FONT_B, FONT_B2] if bold else [FONT]) + [FONT_B2, FONT]:
        try:
            return ImageFont.truetype(p, size)
        except Exception:
            continue
    return ImageFont.load_default()


def deg2tile(lat, lng, z):
    n = 2 ** z
    x = (lng + 180.0) / 360.0 * n
    rad = math.radians(lat)
    y = (1.0 - math.log(math.tan(rad) + 1.0 / math.cos(rad)) / math.pi) / 2.0 * n
    return x, y


def fetch_tile(z, x, y):
    cache = "/workspace/tmp/v227_tiles"
    os.makedirs(cache, exist_ok=True)
    n = 2 ** z
    path = os.path.join(cache, f"{z}_{x % n}_{y}.png")
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return Image.open(path).convert("RGB")
    url = f"https://tile.openstreetmap.org/{z}/{x % n}/{y}.png"
    req = urllib.request.Request(url, headers={"User-Agent": "BalniHudMapsPreview/2.27 (verification)"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = resp.read()
    open(path, "wb").write(data)
    return Image.open(io.BytesIO(data)).convert("RGB")


def road_mask(img):
    """OutlineFilter.isRoadColor / isMajorRoadColor 와 같은 색 조건."""
    a = np.asarray(img).astype(np.int32)
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    mn = np.minimum(np.minimum(r, g), b)
    mx = np.maximum(np.maximum(r, g), b)
    white = (mn >= 232) & ((mx - mn) <= 7)
    yellow = (r >= 243) & (g >= 244) & (b >= 150) & (b <= 205)
    orange = (r >= 244) & (g >= 190) & (g <= 235) & (b >= 140) & (b <= 195)
    major = (r >= 244) & (g >= 150) & (g <= 199) & (b >= 130) & (b <= 180)
    pink = (r >= 215) & (r <= 246) & (g >= 120) & (g <= 168) & (b >= 140) & (b <= 190)
    return white, (yellow | orange | major | pink)


def render_base_map(lat, lng, zoom, w, h):
    """저대비 2단 톤 지도 — 건물은 그리지 않고 도로만 은은하게."""
    fx, fy = deg2tile(lat, lng, zoom)
    gpx, gpy = fx * TILE, fy * TILE
    tile_cx, tile_cy = int(gpx // TILE), int(gpy // TILE)
    out = np.zeros((h, w, 3), dtype=np.uint8)
    span = 3
    for dty in range(-span, span + 1):
        for dtx in range(-span, span + 1):
            tx, ty = tile_cx + dtx, tile_cy + dty
            if ty < 0 or ty >= 2 ** zoom:
                continue
            try:
                img = fetch_tile(zoom, tx, ty)
            except Exception as exc:
                print(f"tile {zoom}/{tx}/{ty} 실패: {exc}")
                continue
            white, major = road_mask(img)
            layer = np.zeros((TILE, TILE, 3), dtype=np.uint8)
            layer[white] = DIM_MINOR
            layer[major] = DIM_MAJOR
            # 굵은 선을 조금 얇게 보이도록 1px 축소 느낌으로 가장자리만 남긴다
            edge = np.zeros_like(white)
            edge[1:, :] |= white[:-1, :] & ~white[1:, :]
            edge[:, 1:] |= white[:, :-1] & ~white[:, 1:]
            edge[:-1, :] |= white[1:, :] & ~white[:-1, :]
            edge[:, :-1] |= white[:, 1:] & ~white[:, :-1]
            edge_m = np.zeros_like(major)
            edge_m[1:, :] |= major[:-1, :] & ~major[1:, :]
            edge_m[:, 1:] |= major[:, :-1] & ~major[:, 1:]
            edge_m[:-1, :] |= major[1:, :] & ~major[:-1, :]
            edge_m[:, :-1] |= major[:, 1:] & ~major[:, :-1]
            layer[edge] = DIM_MINOR
            layer[edge_m] = DIM_MAJOR
            visible = edge | edge_m
            layer[~visible] = (0, 0, 0)
            sx = int((tx * TILE - gpx) + w / 2)
            sy = int((ty * TILE - gpy) + h / 2)
            x0, y0 = max(0, sx), max(0, sy)
            x1, y1 = min(w, sx + TILE), min(h, sy + TILE)
            if x1 <= x0 or y1 <= y0:
                continue
            out[y0:y1, x0:x1] = layer[y0 - sy:y1 - sy, x0 - sx:x1 - sx]
    return Image.fromarray(out)


def project(lat, lng, center, zoom, w, h, anchor=None):
    cx, cy = deg2tile(center[0], center[1], zoom)
    px, py = deg2tile(lat, lng, zoom)
    ax, ay = anchor if anchor else (w / 2, h / 2)
    return (px - cx) * TILE + ax, (py - cy) * TILE + ay


def arrow(draw, cx, cy, size, angle_deg, color=ACCENT):
    """자차 화살표 — angle 0이면 화면 위, 음수 왼쪽, 양수 오른쪽."""
    pts = [(0, -0.55), (-0.34, 0.40), (0, 0.14), (0.34, 0.40)]
    rad = math.radians(angle_deg)
    cos_a, sin_a = math.cos(rad), math.sin(rad)
    poly = []
    for x, y in pts:
        px = x * size
        py = y * size
        poly.append((cx + px * cos_a - py * sin_a, cy + px * sin_a + py * cos_a))
    draw.polygon(poly, fill=color)


def turn_icon(draw, cx, cy, size, kind, color=ACCENT):
    lw = max(2, int(size * 0.16))
    if kind == "left":
        draw.line([(cx + size * 0.18, cy + size * 0.42), (cx + size * 0.18, cy - size * 0.1)],
                  fill=color, width=lw)
        draw.line([(cx + size * 0.18, cy - size * 0.1), (cx - size * 0.16, cy - size * 0.1)],
                  fill=color, width=lw)
        draw.polygon([(cx - size * 0.42, cy - size * 0.1),
                      (cx - size * 0.12, cy - size * 0.32),
                      (cx - size * 0.12, cy + size * 0.12)], fill=color)
    elif kind == "right":
        draw.line([(cx - size * 0.18, cy + size * 0.42), (cx - size * 0.18, cy - size * 0.1)],
                  fill=color, width=lw)
        draw.line([(cx - size * 0.18, cy - size * 0.1), (cx + size * 0.16, cy - size * 0.1)],
                  fill=color, width=lw)
        draw.polygon([(cx + size * 0.42, cy - size * 0.1),
                      (cx + size * 0.12, cy - size * 0.32),
                      (cx + size * 0.12, cy + size * 0.12)], fill=color)
    else:  # straight
        draw.line([(cx, cy + size * 0.42), (cx, cy - size * 0.16)], fill=color, width=lw)
        draw.polygon([(cx, cy - size * 0.46), (cx - size * 0.26, cy - size * 0.12),
                      (cx + size * 0.26, cy - size * 0.12)], fill=color)


def render(
    w, h, center, zoom, heading, route, arrow_angle, maneuver, instruction, distance_text,
    badge="", speed_text="", limit_text="", bottom_box=True, title="", caption=""
):
    frame = Image.new("RGB", (w, h), (0, 0, 0))
    pad = 8
    map_top = CONTENT_TOP
    map_h = h - pad - map_top
    map_w = w - 2 * pad
    base = render_base_map(route[0][0], route[0][1], zoom, map_w, map_h)
    frame.paste(base, (pad, map_top))
    draw = ImageDraw.Draw(frame)

    # 경로선 (고대비) — 내 위치를 지도 영역 62% 지점에 둔다
    anchor = (map_w / 2, map_h * 0.62)
    pts = [project(lat, lng, route[0], zoom, map_w, map_h, anchor) for lat, lng in route]
    pts = [(x + pad, y + map_top) for x, y in pts]
    if len(pts) >= 2:
        draw.line(pts, fill=ACCENT, width=10, joint="curve")

    # 내 위치 화살표
    ax, ay = pts[0] if pts else (w / 2, map_top + map_h / 2)
    arrow(draw, ax, ay, 30, arrow_angle)

    # 상태줄
    status = "BT:연결  WiFi:연결  BAT:86%  GPS:양호"
    if speed_text:
        status += f"  {speed_text}"
    if limit_text:
        status += f"  제한:{limit_text}"
    draw.text((8, STATUS_BAR_Y - 12), status, fill=DIM_TEXT, font=font(11))
    draw.text((w - 8, STATUS_BAR_Y - 12), "[ 전체 ]", fill=DIM_TEXT, font=font(11), anchor="ra")

    # 상단 안내 띠 (검정으로 지도 덮기)
    band_bottom = int(h * GUIDANCE_BAND)
    draw.rectangle([pad, map_top - 2, w - pad, band_bottom], fill=(0, 0, 0))
    turn_icon(draw, pad + 14, map_top + 13, 26, maneuver)
    draw.text((pad + 34, map_top + 3), instruction, fill=BODY, font=font(20))
    draw.text((w - pad, map_top + 3), distance_text, fill=BODY, font=font(18), anchor="ra")

    y = map_top + 34
    if badge:
        bw = len(badge) * 13 + 12
        draw.rectangle([pad, y, pad + bw, y + 18], outline=ACCENT, width=2)
        draw.text((pad + 6, y + 2), badge, fill=ACCENT, font=font(13, bold=True))
        y += 24
    draw.line([(pad, y), (w - pad, y)], fill=(0, 68, 0), width=1)

    # 하단 회전 화살표 박스 (교차로 300m 안)
    if bottom_box:
        size = 44
        cx = w / 2
        bottom = h - 8
        top = bottom - size
        draw.rectangle([cx - size / 2, top, cx + size / 2, bottom], outline=ACCENT, width=2)
        turn_icon(draw, cx, (top + bottom) / 2, size * 0.62, maneuver)

    if title:
        draw.text((w - 8, h - 8), title, fill=(120, 120, 120), font=font(10), anchor="rd")
    if caption:
        draw.text((8, h - 22), caption, fill=(150, 150, 150), font=font(11))
    return frame


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_glasses_v2_27.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    # 1) 일반도로 — 250m 앞 좌회전 (인천 서구청 앞)
    c1 = (37.5450, 126.6760)
    r1 = [c1,
          (c1[0] + 0.0009, c1[1]),
          (c1[0] + 0.0022, c1[1]),
          (c1[0] + 0.0022, c1[1] - 0.0016),
          (c1[0] + 0.0022, c1[1] - 0.0032)]
    f1 = render(480, 640, c1, 16, 0.0, r1, -34.0, "left", "좌회전 — 서구청사거리", "240 m",
                badge="", speed_text="48 km/h", limit_text="50km/h",
                title="v2.27 일반도로", caption="사전 안내 · 화살표가 안내(좌회전) 방향")

    # 2) 고속도로 — 500m 앞 진출, 배지 + 완만한 확대
    c2 = (37.3905, 127.1115)   # 판교IC 부근 경부고속도로
    r2 = [c2,
          (c2[0] + 0.0040, c2[1]),
          (c2[0] + 0.0080, c2[1]),
          (c2[0] + 0.0100, c2[1] + 0.0012)]
    f2 = render(480, 640, c2, 15, 0.0, r2, 0.0, "straight", "직진 — 경부고속도로", "1.2 km",
                badge="고속도로 경부", speed_text="98 km/h", limit_text="100km/h",
                bottom_box=False, title="v2.27 고속도로",
                caption="고속도로 배지 · 직진은 화살표 정면")

    # 3) 고속도로 IC 분기 — 150m 앞 진출, 화살표 오른쪽
    c3 = (37.3925, 127.1150)
    r3 = [c3,
          (c3[0] + 0.0012, c3[1]),
          (c3[0] + 0.0022, c3[1]),
          (c3[0] + 0.0028, c3[1] + 0.0010),
          (c3[0] + 0.0030, c3[1] + 0.0022)]
    f3 = render(480, 640, c3, 15, 0.0, r3, 28.0, "right", "고속도로 출구 — 판교IC", "150 m",
                badge="고속도로 경부", speed_text="92 km/h", limit_text="100km/h",
                title="v2.27 IC 분기", caption="IC 분기 · 좌/우 안내와 화살표 일치")

    gap = 16
    sheet = Image.new("RGB", (480 * 3 + gap * 4, 640 + gap * 2), (18, 18, 18))
    for i, f in enumerate([f1, f2, f3]):
        sheet.paste(f, (gap + i * (480 + gap), gap))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")


if __name__ == "__main__":
    main()
