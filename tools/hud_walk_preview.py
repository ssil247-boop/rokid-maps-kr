#!/usr/bin/env python3
"""
v2.21 도보 HUD 미리보기 렌더러 — 안경에서 보이는 화면을 실제 타일로 재현한다.

목적: (1) 도보 지도가 v2.20(zoom 18)보다 얼마나 커졌는지 눈으로 확인,
      (2) 새 도보 회전 화살표 상자가 화면 아래 가장자리에 놓여 정중앙 걷는 길을 가리지 않는지 확인,
      (3) 480x640 / 640x480 화면에서 상자가 화면 밖으로 나가지 않는지 확인.

안경 HUD(HudView.kt)와 같은 배치 상수를 쓰고, 타일은 OutlineFilter 와 같은 방식(Sobel + 백분위 임계값)으로
초록 윤곽선만 남긴다. 실제 앱 렌더링 코드는 아니므로 픽셀 단위로 완전히 같지는 않다(배치·크기 확인용).

사용:
  python3 tools/hud_walk_preview.py out.png
"""
import io
import math
import os
import sys
import urllib.request

import numpy as np
from PIL import Image, ImageDraw, ImageFont

TILE = 256
# 인천 서구청 앞 도보 경로(시뮬레이션과 같은 좌표)
ROUTE = [
    (37.5450, 126.6760),
    (37.5468, 126.6760),
    (37.5468, 126.6774),
    (37.5491, 126.6774),
]
CENTER = (37.5450, 126.6760)
BEARING = 0.0  # 정북 진행으로 단순화

# HudRenderPolicy / HudView 상수
STATUS_BAR_Y = 60
CONTENT_TOP = 66
WALK_AHEAD_FRACTION = 0.18
WALK_ARROW_BOX_SIZE = 78
WALK_ARROW_BOX_MARGIN = 8
WALK_ARROW_LABEL_HEIGHT = 18
WALK_ARROW_LABEL_HALF_WIDTH = 34
GREEN = (0, 255, 0)
GREEN_DIM = (0, 136, 0)
GREEN_BRIGHT = (0, 255, 102)
FONT_PATH = "/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"
FONT_BOLD_PATH = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"


def font(size, bold=False):
    path = FONT_BOLD_PATH if bold else FONT_PATH
    try:
        return ImageFont.truetype(path, size)
    except Exception:
        return ImageFont.load_default()


def deg2tile(lat, lng, z):
    n = 2 ** z
    x = (lng + 180.0) / 360.0 * n
    lat_rad = math.radians(lat)
    y = (1.0 - math.log(math.tan(lat_rad) + 1.0 / math.cos(lat_rad)) / math.pi) / 2.0 * n
    return x, y


def fetch_tile(z, x, y, cache_dir="/workspace/tmp/walkpreview_tiles"):
    os.makedirs(cache_dir, exist_ok=True)
    n = 2 ** z
    path = os.path.join(cache_dir, f"{z}_{x % n}_{y}.png")
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return Image.open(path).convert("RGB")
    url = f"https://tile.openstreetmap.org/{z}/{x % n}/{y}.png"
    req = urllib.request.Request(url, headers={"User-Agent": "BalniHudMapsPreview/2.21 (verification)"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = resp.read()
    with open(path, "wb") as f:
        f.write(data)
    return Image.open(io.BytesIO(data)).convert("RGB")


def outline(img, scale=1.0):
    """Sobel 윤곽선 → 초록 1~2px 선, 나머지는 검정 (OutlineFilter 근사)."""
    if scale != 1.0:
        img = img.resize((int(img.width * scale), int(img.height * scale)), Image.BILINEAR)
    rgb = np.asarray(img).astype(np.int32)
    lum = (rgb[..., 0] * 77 + rgb[..., 1] * 150 + rgb[..., 2] * 29) >> 8
    gx = np.zeros_like(lum)
    gy = np.zeros_like(lum)
    gx[1:-1, 1:-1] = (
        -lum[:-2, :-2] + lum[:-2, 2:] - 2 * lum[1:-1, :-2] + 2 * lum[1:-1, 2:] - lum[2:, :-2] + lum[2:, 2:]
    )
    gy[1:-1, 1:-1] = (
        -lum[:-2, :-2] - 2 * lum[:-2, 1:-1] - lum[:-2, 2:] + lum[2:, :-2] + 2 * lum[2:, 1:-1] + lum[2:, 2:]
    )
    mag = np.sqrt(gx.astype(np.float64) ** 2 + gy.astype(np.float64) ** 2)
    thr = max(26, np.percentile(mag[1:-1, 1:-1], 88))
    keep = mag >= thr
    out = np.zeros((img.height, img.width, 3), dtype=np.uint8)
    out[keep] = GREEN_BRIGHT
    # 1px 확장(안경에서 선이 보이도록) — 도보는 굵게 보이게 2px
    if scale > 1.0:
        grow = keep.copy()
        grow[1:, :] |= keep[:-1, :]
        grow[:-1, :] |= keep[1:, :]
        grow[:, 1:] |= keep[:, :-1]
        grow[:, :-1] |= keep[:, 1:]
        out[grow] = GREEN_BRIGHT
    return Image.fromarray(out)


def draw_arrow(draw, cx, cy, size, kind):
    lw = max(2, int(size * 0.14))
    if kind == "right":
        x0 = cx - size * 0.26
        y0 = cy - size * 0.24
        draw.line([(x0, cy + size * 0.46), (x0, y0 + size * 0.1)], fill=GREEN_BRIGHT, width=lw)
        draw.arc([x0 - size * 0.0, y0 - size * 0.2, x0 + size * 0.4, y0 + size * 0.2], 180, 270,
                 fill=GREEN_BRIGHT, width=lw)
        tipx = cx + size * 0.46
        draw.polygon([(tipx, y0), (tipx - size * 0.22, y0 - size * 0.17),
                      (tipx - size * 0.22, y0 + size * 0.17)], fill=GREEN_BRIGHT)
    else:  # straight
        draw.line([(cx, cy + size * 0.46), (cx, cy - size * 0.16)], fill=GREEN_BRIGHT, width=lw)
        draw.polygon([(cx, cy - size * 0.46), (cx - size * 0.24, cy - size * 0.16),
                      (cx + size * 0.24, cy - size * 0.16)], fill=GREEN_BRIGHT)


def render(w, h, zoom, scale, with_big_arrow, title, instruction, distance_text):
    """HUD 한 프레임을 그린다."""
    frame = Image.new("RGB", (w, h), (0, 0, 0))
    draw = ImageDraw.Draw(frame)

    # 지도 영역
    pad = 8
    map_top = CONTENT_TOP
    map_h = h - pad - map_top
    map_w = w - 2 * pad

    # 화면 중심(도보는 진행 방향으로 조금 밀림)
    ahead_px = map_h * WALK_AHEAD_FRACTION
    cxp = pad + map_w / 2
    cyp = map_top + map_h / 2

    # 타일 붙이기
    bx, by = deg2tile(CENTER[0], CENTER[1], zoom)
    gpx = bx * TILE
    gpy = by * TILE
    tile_cx = int(gpx // TILE)
    tile_cy = int(gpy // TILE)
    span = 3
    map_img = Image.new("RGB", (map_w, map_h), (0, 0, 0))
    for dty in range(-span, span + 1):
        for dtx in range(-span, span + 1):
            tx, ty = tile_cx + dtx, tile_cy + dty
            if ty < 0 or ty >= 2 ** zoom:
                continue
            try:
                tile = outline(fetch_tile(zoom, tx, ty), scale=scale)
            except Exception as exc:  # 타일 서버 실패는 건너뛴다
                print(f"tile {zoom}/{tx}/{ty} 실패: {exc}")
                continue
            size_px = int(TILE * scale)
            sx = (tx * TILE - gpx) * scale + cxp
            sy = (ty * TILE - gpy) * scale + cyp
            # map_img 좌표계로 옮긴다
            map_img.paste(tile, (int(sx - pad), int(sy - map_top)))

    # 경로선
    rdraw = ImageDraw.Draw(map_img)
    pts = []
    for (lat, lng) in ROUTE:
        fx, fy = deg2tile(lat, lng, zoom)
        sx = (fx * TILE - gpx) * scale + cxp - pad
        sy = (fy * TILE - gpy) * scale + cyp - map_top
        pts.append((sx, sy))
    rdraw.line(pts[:2], fill=GREEN_BRIGHT, width=10, joint="curve")
    rdraw.line(pts[1:3], fill=GREEN_BRIGHT, width=10, joint="curve")
    rdraw.line(pts[2:], fill=GREEN_BRIGHT, width=10, joint="curve")

    frame.paste(map_img, (pad, map_top))
    draw = ImageDraw.Draw(frame)

    # 내 위치 화살표(지도 중심 아래)
    ax, ay = cxp, cyp + ahead_px
    draw.polygon([(ax, ay - 16), (ax - 10, ay + 12), (ax, ay + 5), (ax + 10, ay + 12)], fill=GREEN_BRIGHT)

    # 상태줄
    draw.text((8, STATUS_BAR_Y - 12), "BT:연결  WiFi:연결  BAT:88%  GPS:양호  4 km/h",
              fill=GREEN_DIM, font=font(11))
    draw.text((w - 8, STATUS_BAR_Y - 12), "[ 전체 ]", fill=GREEN_DIM, font=font(11), anchor="ra")

    # 상단 안내 띠 (화살표 + 문장 + 거리) — 앱과 같이 검정으로 덮어 지도 선이 비치지 않게 한다
    band_top = CONTENT_TOP
    draw.rectangle([pad, band_top - 2, w - pad, band_top + 46], fill=(0, 0, 0))
    draw_arrow(draw, pad + 12, band_top + 13, 24, "right")
    draw.text((pad + 30, band_top + 4), instruction, fill=GREEN, font=font(20))
    draw.text((w - pad, band_top + 4), distance_text, fill=GREEN, font=font(18), anchor="ra")
    draw.line([(pad, band_top + 34), (w - pad, band_top + 34)], fill=(0, 68, 0), width=1)

    # 하단 큰 화살표 상자 (v2.21)
    if with_big_arrow:
        size = WALK_ARROW_BOX_SIZE
        cx2 = w / 2
        bottom = h - WALK_ARROW_BOX_MARGIN
        top = bottom - size
        draw.rectangle([cx2 - size / 2, top, cx2 + size / 2, bottom], fill=(0, 0, 0), outline=GREEN_BRIGHT, width=2)
        draw_arrow(draw, cx2, (top + bottom) / 2, size * 0.68, "right")
        draw.rectangle([cx2 - WALK_ARROW_LABEL_HALF_WIDTH, top - WALK_ARROW_LABEL_HEIGHT + 1,
                        cx2 + WALK_ARROW_LABEL_HALF_WIDTH, top - 1], fill=(0, 0, 0))
        draw.text((cx2, top - 5), distance_text, fill=GREEN_BRIGHT, font=font(16), anchor="md")

    # 정중앙 40% 비움 구간 표시(검증용 보조선)
    for fy in (0.30, 0.70):
        y = int(h * fy)
        for x0 in range(0, w, 12):
            draw.line([(x0, y), (min(x0 + 6, w), y)], fill=(60, 60, 60), width=1)
    draw.text((6, int(h * 0.30) + 3), "중앙 40% 비움", fill=(70, 70, 70), font=font(10))

    # 제목(미리보기 설명용)
    draw.text((w - 6, h - 6), title, fill=(120, 120, 120), font=font(10), anchor="rd")
    return frame


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/rokid-maps-kr/preview_v2_21_walking.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    frames = [
        (480, 640, 18, 1.0, False, "v2.20  zoom18 x1.0", "우회전 — 인천대로", "120 m"),
        (480, 640, 19, 1.6, True, "v2.21  zoom19 x1.6", "우회전 — 인천대로", "80 m"),
        (640, 480, 19, 1.6, True, "v2.21  640x480", "우회전 — 인천대로", "80 m"),
        (480, 640, 19, 2.0, True, "v2.21 교차로 자동확대 x2.0", "우회전 — 인천대로", "18 m"),
    ]
    rendered = [render(*f) for f in frames]

    gap = 16
    label_h = 26
    total_w = sum(f.width for f in rendered) + gap * (len(rendered) + 1)
    total_h = max(f.height for f in rendered) + label_h + gap * 2
    sheet = Image.new("RGB", (total_w, total_h), (18, 18, 18))
    sdraw = ImageDraw.Draw(sheet)
    x = gap
    for f, meta in zip(rendered, frames):
        sheet.paste(f, (x, gap))
        sdraw.text((x, gap + f.height + 6), meta[5], fill=(200, 200, 200), font=font(13))
        x += f.width + gap
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")


if __name__ == "__main__":
    main()
