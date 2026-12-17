#!/usr/bin/env python3
"""
v2.28 안경 HUD 예상화면 렌더러 (480x640).

HudView.kt / HudRenderPolicy.kt / LaneGuidePolicy.kt 의 v2.28 규칙을 같은 상수로 재현한다:
  - **지하차도 배지** `지하차도 진입` / `지하차도 우측 옆길` (상단 안내 띠, 고속도로 배지와 같은 줄)
  - **차선 박스** — 하단 회전 화살표 옆 칸 `[↰][↰][ ][ ]` / `[ ][ ][ ][↱]`
    (칸 13×18 · 간격 2 · 화살표 박스(44) 오른쪽 6px)
  - **원형 제한속도 표지** — 오른쪽 위 상단 띠에 원형 테두리+숫자, 그 왼쪽에 현재 속도
    과속이면 진한 단계(굵은 글씨·굵은 테두리)와 보통 단계를 번갈아 점멸
  - **고속도로 진입 주의** — 하단 내비 안내 바로 위 한 줄 경고 밴드
  - **내비 종료 후 하단 모드 유지** — 안내가 끝나도 전체 모드로 바뀌지 않는다

사용:
  python3 tools/hud_preview_v228.py screenshots/preview_glasses_v2_28.png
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
BODY = (0, 204, 0)
DIM_TEXT = (0, 136, 0)
DIM_MAJOR = (0, 132, 56)
DIM_MINOR = (0, 62, 28)
FONT = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
FONT_B = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Bold.ttf"
FONT_B2 = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"

# HudRenderPolicy v2.28 상수
SPEED_SIGN_DIAMETER = 44
SPEED_SIGN_STROKE = 2.5
SPEED_PANEL_TOP = 66
SPEED_PANEL_MARGIN_RIGHT = 8
SPEED_PANEL_TEXT_SIZE = 26
SPEED_PANEL_TEXT_W = 48
SPEED_PANEL_GAP = 6
LANE_CELL_W = 16
LANE_CELL_H = 20
LANE_CELL_GAP = 2
LANE_CELL_START_GAP = 6
ARROW_BOX_SIZE = 44
ARROW_BOX_MARGIN = 8
WARNING_BAND_HEIGHT = 24
WARNING_BAND_GAP = 4
WARNING_BAND_MARGIN_X = 8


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
    cache = "/workspace/tmp/v228_tiles"
    os.makedirs(cache, exist_ok=True)
    n = 2 ** z
    path = os.path.join(cache, f"{z}_{x % n}_{y}.png")
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return Image.open(path).convert("RGB")
    url = f"https://tile.openstreetmap.org/{z}/{x % n}/{y}.png"
    req = urllib.request.Request(url, headers={"User-Agent": "BalniHudMapsPreview/2.28 (verification)"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = resp.read()
    open(path, "wb").write(data)
    return Image.open(io.BytesIO(data)).convert("RGB")


def road_mask(img):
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
    pts = [(0, -0.55), (-0.34, 0.40), (0, 0.14), (0.34, 0.40)]
    rad = math.radians(angle_deg)
    cos_a, sin_a = math.cos(rad), math.sin(rad)
    poly = []
    for x, y in pts:
        px, py = x * size, y * size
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
    else:
        draw.line([(cx, cy + size * 0.42), (cx, cy - size * 0.16)], fill=color, width=lw)
        draw.polygon([(cx, cy - size * 0.46), (cx - size * 0.26, cy - size * 0.12),
                      (cx + size * 0.26, cy - size * 0.12)], fill=color)


def speed_panel(draw, w, speed, limit, over, bright):
    """HudView.drawSpeedPanel 과 같은 배치 — 오른쪽 위 원형 표지 + 그 왼쪽 현재 속도."""
    panel_w = SPEED_PANEL_TEXT_W + SPEED_PANEL_GAP + SPEED_SIGN_DIAMETER
    right = w - SPEED_PANEL_MARGIN_RIGHT
    left = right - panel_w
    top = SPEED_PANEL_TOP
    bottom = top + SPEED_SIGN_DIAMETER
    draw.rectangle([left - 3, top - 3, right + 3, bottom + 3], fill=(0, 0, 0))

    speed_color = ACCENT if (not over or bright) else BODY
    draw.text((left + SPEED_PANEL_TEXT_W, (top + bottom) / 2), str(speed),
              fill=speed_color, font=font(SPEED_PANEL_TEXT_SIZE, bold=(not over or bright)), anchor="rm")
    draw.text((left + SPEED_PANEL_TEXT_W, top - 1), "km/h", fill=speed_color, font=font(9), anchor="rt")

    cx = right - SPEED_SIGN_DIAMETER / 2
    cy = (top + bottom) / 2
    r = SPEED_SIGN_DIAMETER / 2 - SPEED_SIGN_STROKE / 2
    ring_color = ACCENT if (over and bright) else BODY
    width = 4 if (over and bright) else 3
    draw.ellipse([cx - r, cy - r, cx + r, cy + r], outline=ring_color, width=width)
    num_color = ACCENT if (over and bright) else BODY
    draw.text((cx, cy), str(limit), fill=num_color, font=font(20, bold=(over and bright)), anchor="mm")


def lane_cells(draw, w, h, codes):
    """HudView.drawLaneCells — 회전 화살표 박스 오른쪽에 칸을 나란히."""
    if not codes:
        return
    n = len(codes)
    row_w = n * LANE_CELL_W + (n - 1) * LANE_CELL_GAP
    center_y = h - ARROW_BOX_MARGIN - ARROW_BOX_SIZE / 2
    left = w / 2 + ARROW_BOX_SIZE / 2 + LANE_CELL_START_GAP
    top = center_y - LANE_CELL_H / 2
    bottom = center_y + LANE_CELL_H / 2
    if left + row_w > w:
        return
    for i, code in enumerate(codes):
        x0 = left + i * (LANE_CELL_W + LANE_CELL_GAP)
        x1 = x0 + LANE_CELL_W
        usable = code != "-"
        draw.rounded_rectangle([x0, top, x1, bottom], radius=3,
                               outline=ACCENT if usable else (0, 90, 40), width=2 if usable else 1)
        if usable:
            lane_arrow(draw, (x0 + x1) / 2, (top + bottom) / 2, code)


def lane_arrow(draw, cx, cy, code):
    """HudView.drawLaneArrow 와 같은 작은 도형 화살표(열린 화살촉)."""
    lw = 2
    if code in ("L", "R"):
        s = -1 if code == "L" else 1
        draw.line([(cx - s * 3, cy + 8), (cx - s * 3, cy - 4), (cx + s * 4, cy - 4)], fill=ACCENT, width=lw)
        draw.line([(cx + s * 1, cy - 7), (cx + s * 4, cy - 4), (cx + s * 1, cy - 1)], fill=ACCENT, width=lw)
    elif code == "U":
        draw.line([(cx + 3, cy + 8), (cx + 3, cy - 2), (cx - 3, cy - 2), (cx - 3, cy + 3)], fill=ACCENT, width=lw)
        draw.line([(cx - 6, cy), (cx - 3, cy + 3), (cx, cy)], fill=ACCENT, width=lw)
    else:
        draw.line([(cx, cy + 8), (cx, cy - 5)], fill=ACCENT, width=lw)
        draw.line([(cx - 3, cy - 2), (cx, cy - 5), (cx + 3, cy - 2)], fill=ACCENT, width=lw)


def warning_band(draw, w, h, text, bottom_nav=True):
    nav_h = (ARROW_BOX_MARGIN + ARROW_BOX_SIZE) if bottom_nav else ARROW_BOX_MARGIN
    bottom = h - nav_h - WARNING_BAND_GAP
    top = bottom - WARNING_BAND_HEIGHT
    draw.rectangle([WARNING_BAND_MARGIN_X, top, w - WARNING_BAND_MARGIN_X, bottom],
                   outline=ACCENT, width=2)
    draw.text((WARNING_BAND_MARGIN_X + 7, (top + bottom) / 2), text, fill=ACCENT, font=font(16, bold=True), anchor="lm")


def render(
    w, h, center, zoom, route, arrow_angle, maneuver, instruction, distance_text,
    badges=(), speed=None, limit=None, over=False, bright=True,
    bottom_box=True, lane_codes=(), warning="", title="", caption=""
):
    frame = Image.new("RGB", (w, h), (0, 0, 0))
    pad = 8
    map_top = CONTENT_TOP
    map_h = h - pad - map_top
    map_w = w - 2 * pad
    base = render_base_map(route[0][0], route[0][1], zoom, map_w, map_h)
    frame.paste(base, (pad, map_top))
    draw = ImageDraw.Draw(frame)

    anchor = (map_w / 2, map_h * 0.62)
    pts = [project(lat, lng, route[0], zoom, map_w, map_h, anchor) for lat, lng in route]
    pts = [(x + pad, y + map_top) for x, y in pts]
    if len(pts) >= 2:
        draw.line(pts, fill=ACCENT, width=10, joint="curve")
    # 나침반 (v2.28: 속도 영역이 있으면 그 아래로 내린다)
    compass_cy = CONTENT_TOP + 30 + (SPEED_SIGN_DIAMETER + 10 if speed is not None else 0)
    draw.ellipse([w - 42 - 24, compass_cy - 24, w - 42 + 24, compass_cy + 24], outline=BODY, width=1)
    draw.text((w - 42, compass_cy - 10), "N", fill=BODY, font=font(14), anchor="mm")

    ax, ay = pts[0] if pts else (w / 2, map_top + map_h / 2)
    arrow(draw, ax, ay, 30, arrow_angle)

    status = "BT:연결  WiFi:연결  BAT:86%  GPS:양호"
    draw.text((8, STATUS_BAR_Y - 12), status, fill=DIM_TEXT, font=font(11))
    draw.text((w - 8, STATUS_BAR_Y - 12), "[ 전체 ]", fill=DIM_TEXT, font=font(11), anchor="ra")

    band_bottom = int(h * GUIDANCE_BAND)
    draw.rectangle([pad, map_top - 2, w - pad, band_bottom], fill=(0, 0, 0))
    avail = w - 2 * pad - ((SPEED_PANEL_TEXT_W + SPEED_PANEL_GAP + SPEED_SIGN_DIAMETER + 6) if speed is not None else 0)
    turn_icon(draw, pad + 14, map_top + 13, 26, maneuver)
    draw.text((pad + 30, map_top - 3), instruction, fill=BODY, font=font(19), anchor="lt")
    draw.text((pad + avail, map_top + 3), distance_text, fill=BODY, font=font(18), anchor="ra")

    y = map_top + 34
    if badges:
        bx = pad
        for badge in badges:
            bw = len(badge) * 13 + 12
            if bx + bw > pad + avail:
                break
            draw.rectangle([bx, map_top + 26, bx + bw, map_top + 44], outline=ACCENT, width=2)
            draw.text((bx + 6, map_top + 28), badge, fill=ACCENT, font=font(13, bold=True))
            bx += bw + 4
        y = map_top + 26 + 18 + 6
    draw.line([(pad, y), (w - pad, y)], fill=(0, 68, 0), width=1)

    if bottom_box:
        cx = w / 2
        bottom = h - ARROW_BOX_MARGIN
        top = bottom - ARROW_BOX_SIZE
        draw.rectangle([cx - ARROW_BOX_SIZE / 2, top, cx + ARROW_BOX_SIZE / 2, bottom], outline=ACCENT, width=2)
        turn_icon(draw, cx, (top + bottom) / 2, ARROW_BOX_SIZE * 0.62, maneuver)
        lane_cells(draw, w, h, lane_codes)

    if warning:
        warning_band(draw, w, h, warning, bottom_nav=bottom_box)

    if speed is not None and limit is not None:
        speed_panel(draw, w, speed, limit, over, bright)

    return frame


def render_bottom_mode(w, h, center, zoom, route, speed, limit, caption=""):
    """내비 안내가 끝난 뒤 — **하단 모드(스트립) 유지** (v2.28 추가 요청)."""
    frame = Image.new("RGB", (w, h), (0, 0, 0))
    pad = 6
    dir_strip_h = 52
    map_top = int(h - h * 0.25)
    map_h = int(h * 0.25 - dir_strip_h)
    base = render_base_map(center[0], center[1], zoom, w - 2 * pad, map_h - pad)
    frame.paste(base, (pad, int(map_top + pad)))
    draw = ImageDraw.Draw(frame)
    draw.rectangle([pad, map_top + pad, w - pad, map_top + map_h], outline=(0, 92, 40), width=1)

    # 내 위치 화살표
    arrow(draw, w / 2, map_top + pad + (map_h - pad) * 0.6, 26, 0)

    status = "BT:연결  WiFi:연결  BAT:86%  GPS:양호"
    draw.text((8, STATUS_BAR_Y - 12), status, fill=DIM_TEXT, font=font(11))
    draw.text((w - 8, STATUS_BAR_Y - 12), "[ 스트립 ]", fill=DIM_TEXT, font=font(11), anchor="ra")

    # 안내가 끝나면 하단 띠는 대기 문구 — 전체 화면으로 바뀌지 않는다
    strip_top = h - dir_strip_h
    draw.rectangle([pad, strip_top, w - pad, h - pad], fill=(0, 0, 0))
    draw.text((pad + 2, strip_top + 8), "Balni의 HUD 내비게이션", fill=ACCENT, font=font(15, bold=True))
    draw.text((pad + 2, strip_top + 28), "내비게이션 대기 중...", fill=BODY, font=font(13))
    return frame


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_glasses_v2_28.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    # 1) 지하차도 진입 — 250m 앞, 좌회전 차선 `[↰][↰][ ][ ]`, 과속(진한 단계)
    c1 = (37.5450, 126.6760)
    r1 = [c1, (c1[0] + 0.0016, c1[1]), (c1[0] + 0.0016, c1[1] - 0.0016)]
    f1 = render(480, 640, c1, 16, r1, -34.0, "left", "지하차도 진입 — 문학지하차도", "240 m",
                badges=["지하차도 진입"], speed=68, limit=50, over=True, bright=True,
                lane_codes=["L", "L", "-", "-"],
                title="v2.28 지하차도 진입", caption="차선 [↰][↰][ ][ ] · 원형 제한속도+현재속도 · 과속 진한 단계")

    # 2) 지하차도 우측 옆길 — 우회전, 끝차로 `[ ][ ][ ][↱]`
    c2 = (37.4563, 126.7052)
    r2 = [c2, (c2[0] + 0.0014, c2[1]), (c2[0] + 0.0014, c2[1] + 0.0012)]
    f2 = render(480, 640, c2, 16, r2, 30.0, "right", "지하차도옆 — 서구청 앞", "180 m",
                badges=["지하차도 우측 옆길"], speed=42, limit=50, over=False,
                lane_codes=["-", "-", "-", "R"],
                title="v2.28 지하차도 옆길", caption="옆길 안내 · 우회전은 끝차로 [ ][ ][ ][↱]")

    # 3) 고속도로 진입 주의 — 경로는 일반도로, 옆에 진입 램프(하단 경고 밴드)
    c3 = (37.5170, 126.6930)  # 인천 서구 가정동 — 고속도로 입구와 옆길이 나란한 구간
    r3 = [c3, (c3[0] + 0.0016, c3[1]), (c3[0] + 0.0032, c3[1] + 0.0006)]
    f3 = render(480, 640, c3, 16, r3, 0.0, "straight", "직진 — 경인고속도로 옆길", "320 m",
                badges=[], speed=54, limit=60, over=False, bottom_box=False,
                warning="! 고속도로 진입 주의",
                title="v2.28 고속도로 진입 주의", caption="옆길 경로 · 하단 경고 밴드 + 짧은 주의 음성")

    # 4) 내비 종료 후 하단 모드 유지
    f4 = render_bottom_mode(480, 640, c2, 16, r2, 38, 50,
                            caption="안내 종료 후에도 [스트립] 유지 — 전체 모드로 강제 전환 없음")

    gap = 16
    cap_h = 34
    sheet = Image.new("RGB", (480 * 4 + gap * 5, 640 + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    captions = [
        "① 지하차도 진입 · 차선 [↰][↰][ ][ ] · 원형 제한속도+현재속도(과속 진한 단계)",
        "② 지하차도 우측 옆길 · 우회전 끝차로 [ ][ ][ ][↱]",
        "③ 경로는 옆길 · 옆에 진입 램프 → 하단 `! 고속도로 진입 주의` 배지 + 짧은 음성",
        "④ 안내 종료 후에도 [스트립] 유지 — 전체 모드로 강제 전환 없음",
    ]
    for i, f in enumerate([f1, f2, f3, f4]):
        x = gap + i * (480 + gap)
        sheet.paste(f, (x, gap))
        draw.text((x + 2, gap + 640 + 8), captions[i], fill=(170, 170, 170), font=font(12))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")


if __name__ == "__main__":
    main()
