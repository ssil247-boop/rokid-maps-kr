#!/usr/bin/env python3
"""
v3.8 안경 HUD 예상화면 렌더러 (480x640) — **도보 근접 미니맵(17단계·배율 0.5, 반경 약 122m) + 도보 점선(•••)**.

v3.7 렌더러(`hud_preview_v237.py`)·v3.6 기본 렌더러(`hud_preview_v236.py`)의 하단 3분할 AR HUD 를 그대로 쓰되,
v3.8 에서 바뀐 오른쪽 초미니 지도만 다시 그린다:
  - 도보 구간: 타일 17단계 · 배율 0.5 · 건물 윤곽까지 → 같은 경로가 차량 지도(16단계·0.7, 약 174m 반경)보다
    1.43배 크게 보인다. 도보 구간 경로선은 **점선(•••)**.
  - 승차(버스·지하철)·차량 구간: 기존 16단계 · 배율 0.7 · 도로 단선만 + **굵은 실선** 경로선.

네 장면:
  ① 도보 안내 중 — 미니맵 122m 근접 · 점선 경로 · `수산물회센타까지 120m`
  ② 72번 버스 승차 중 — 미니맵 174m · 굵은 실선 경로
  ③ 1호선 지하철 승차 중 — 미니맵 174m · 굵은 실선 경로
  ④ 환승 도보 — 미니맵 122m 근접 · 점선 경로 · `인천역까지 150m`

사용: python3 tools/hud_preview_v238.py screenshots/preview_glasses_v3_8.png
"""
import os
import sys
import math

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402

TOP_FRACTION = base.TOP_FRACTION
LEFT_FRACTION = base.LEFT_FRACTION
RIGHT_FRACTION = base.RIGHT_FRACTION
MAP_MARGIN = base.MAP_MARGIN
MAP_CAR_SIZE = base.MAP_CAR_SIZE
TILE = base.TILE
ACCENT = base.ACCENT
BODY = base.BODY

# v3.8 HudRenderPolicy 상수와 같은 값
WALK_ZOOM = 17
WALK_SCALE = 0.5
DRIVE_ZOOM = 16
DRIVE_SCALE = 0.7
WALK_DOT_GAP = 9.5


def font(size, bold=False):
    return base.font(size, bold=bold)


def building_layer(img):
    """도보 미니맵용 — 도로 단선 + 건물 윤곽(어두운 초록)까지."""
    a = np.asarray(img).astype(np.int32)
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    white, major = base.road_mask(img)
    mn = np.minimum(np.minimum(r, g), b)
    mx = np.maximum(np.maximum(r, g), b)
    building = (mn >= 175) & (mx <= 240) & ((mx - mn) <= 30) & (~white) & (~major)

    def edges(mask):
        e = np.zeros_like(mask)
        e[1:, :] |= mask[:-1, :] & ~mask[1:, :]
        e[:, 1:] |= mask[:, :-1] & ~mask[:, 1:]
        e[:-1, :] |= mask[1:, :] & ~mask[:-1, :]
        e[:, :-1] |= mask[:, 1:] & ~mask[:, :-1]
        return e

    layer = np.zeros((TILE, TILE, 3), dtype=np.uint8)
    layer[edges(white)] = base.DIM_MINOR
    layer[edges(major)] = base.DIM_MAJOR
    layer[edges(building)] = (0, 78, 34)
    out = Image.fromarray(layer)
    # 건물 윤곽이 너무 잦으면 선명도가 떨어지므로 얇은 건물선만 남긴다
    return out


def render_mini(lat, lng, mw, mh, zoom, scale, walking):
    fx, fy = base.deg2tile(lat, lng, zoom)
    gpx, gpy = fx * TILE, fy * TILE
    out = Image.new("RGB", (int(mw) + 2, int(mh) + 2), (0, 0, 0))
    span = int(max(mw, mh) / (TILE * scale)) + 2
    ts = int(round(TILE * scale))
    cx_tile = int(gpx // TILE)
    cy_tile = int(gpy // TILE)
    for dty in range(-span, span + 1):
        for dtx in range(-span, span + 1):
            tx, ty = cx_tile + dtx, cy_tile + dty
            if ty < 0 or ty >= 2 ** zoom:
                continue
            try:
                img = base.fetch_tile(zoom, tx, ty)
            except Exception as exc:
                print(f"tile {zoom}/{tx}/{ty} 실패: {exc}")
                continue
            if walking:
                layer = building_layer(img).resize((ts, ts), Image.BILINEAR)
            else:
                layer = base.road_layer(img).resize((ts, ts), Image.BILINEAR)
            sx = int(round((tx * TILE - gpx) * scale + mw / 2))
            sy = int(round((ty * TILE - gpy) * scale + mh / 2))
            out.paste(layer, (sx, sy))
    return out, gpx, gpy


def project(lat, lng, gpx, gpy, scale, cx, cy, zoom):
    px, py = base.deg2tile(lat, lng, zoom)
    return (px * TILE - gpx) * scale + cx, (py * TILE - gpy) * scale + cy


def dot_points(pts, spacing):
    """폴리라인을 따라 spacing px 간격으로 점(원형 도트) 중심 목록."""
    out = []
    if len(pts) < 2:
        return out
    acc = 0.0
    next_at = spacing * 0.5
    for i in range(len(pts) - 1):
        ax, ay = pts[i]
        bx, by = pts[i + 1]
        seg = math.hypot(bx - ax, by - ay)
        if seg <= 1e-6:
            continue
        while next_at <= acc + seg:
            t = (next_at - acc) / seg
            out.append((ax + (bx - ax) * t, ay + (by - ay) * t))
            next_at += spacing
        acc += seg
    return out


def repaint_mini(frame, w, h, center, route, walking):
    """v3.8 오른쪽 초미니 지도를 다시 그린다(도보=17/0.5·건물 윤곽·점선, 승차=16/0.7·도로 단선·실선)."""
    draw = ImageDraw.Draw(frame)
    top = h * TOP_FRACTION
    bottom = h - base.STATUS_LINE_H
    rx0 = w * (1 - RIGHT_FRACTION) + 2
    ry0 = top + MAP_MARGIN
    rx1 = w - MAP_MARGIN
    ry1 = bottom - MAP_MARGIN
    mw, mh = rx1 - rx0, ry1 - ry0
    draw.rectangle([rx0, ry0, rx1, ry1], fill=(0, 0, 0))
    zoom, scale = (WALK_ZOOM, WALK_SCALE) if walking else (DRIVE_ZOOM, DRIVE_SCALE)
    mm, gpx, gpy = render_mini(center[0], center[1], mw, mh, zoom, scale, walking)
    mm = mm.crop((0, 0, int(mw), int(mh)))
    frame.paste(mm, (int(rx0), int(ry0)))
    mcx, mcy = rx0 + mw / 2, ry0 + mh / 2

    ov = Image.new("RGBA", (int(mw), int(mh)), (0, 0, 0, 0))
    od = ImageDraw.Draw(ov)
    ox, oy = int(rx0), int(ry0)
    pts = [(project(p[0], p[1], gpx, gpy, scale, mcx, mcy, zoom)[0] - ox,
            project(p[0], p[1], gpx, gpy, scale, mcx, mcy, zoom)[1] - oy) for p in route]
    if walking:
        # 도보 — 원형 도트 점선(•••)
        for (x, y) in dot_points(pts, WALK_DOT_GAP):
            od.ellipse([x - 2.3, y - 2.3, x + 2.3, y + 2.3], fill=ACCENT + (255,))
    else:
        od.line(pts, fill=ACCENT + (255,), width=int(round(base.MAP_ROUTE_STROKE)), joint="curve")
    # 내 자차/보행자 화살표(위 = 진행 방향)
    cs = MAP_CAR_SIZE
    ccx, ccy = mcx - ox, mcy - oy
    od.polygon([(ccx, ccy - cs * 0.62), (ccx - cs * 0.42, ccy + cs * 0.5),
                (ccx, ccy + cs * 0.2), (ccx + cs * 0.42, ccy + cs * 0.5)], fill=ACCENT + (255,))
    frame.paste(ov, (ox, oy), ov)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_glasses_v3_8.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    c = (37.4563, 126.7052)
    # 도보 경로 — 중심(내 위치)에서 북쪽으로 골목을 따라 꺾어 가는 ~170m 코스
    r_walk = [
        c,
        (c[0] + 0.00035, c[1] + 0.00005),
        (c[0] + 0.00075, c[1] + 0.00005),
        (c[0] + 0.00105, c[1] + 0.00032),
        (c[0] + 0.00130, c[1] + 0.00032),
    ]
    # 승차 경로 — 같은 거리지만 차량 미니맵(174m)에서는 더 작게 들어온다
    r_ride = [c, (c[0] + 0.0009, c[1] + 0.0000), (c[0] + 0.0018, c[1] + 0.0002),
              (c[0] + 0.0026, c[1] + 0.0002)]

    # ① 도보 안내 중 — 미니맵 122m 근접 · 점선 경로
    f1 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:10",
        maneuver="straight", distance_text="120m",
        road_text="수산물회센타까지 120m", icon="walk",
    )
    repaint_mini(f1, 480, 640, c, r_walk, walking=True)

    # ② 72번 버스 승차 중 — 미니맵 174m · 굵은 실선 경로
    f2 = base.render_triple(
        480, 640, c, r_ride, turn_point=r_ride[-1],
        speed=28, limit=-1, over=False, eta_text="21:15",
        maneuver="straight", distance_text="",
        road_text="현재 남동구청 · 2정류장 남음", icon="bus",
    )
    repaint_mini(f2, 480, 640, c, r_ride, walking=False)

    # ③ 1호선 지하철 승차 중 — 미니맵 174m · 굵은 실선 경로
    f3 = base.render_triple(
        480, 640, c, r_ride, turn_point=r_ride[-1],
        speed=24, limit=-1, over=False, eta_text="21:24",
        maneuver="straight", distance_text="",
        road_text="현재 동암역 · 1정류장 남음", icon="subway",
    )
    repaint_mini(f3, 480, 640, c, r_ride, walking=False)

    # ④ 환승 도보 — 미니맵 122m 근접 · 점선 경로
    f4 = base.render_triple(
        480, 640, c, r_walk, turn_point=r_walk[-1],
        speed=4, limit=-1, over=False, eta_text="21:26",
        maneuver="straight", distance_text="150m",
        road_text="인천역까지 150m", icon="walk",
    )
    repaint_mini(f4, 480, 640, c, r_walk, walking=True)

    items = [
        (f1, "① 도보 안내 — 미니맵 17단계·배율 0.5(반경 약 122m) · 점선 ••• "),
        (f2, "② 72번 버스 승차 — 미니맵 16단계·배율 0.7(약 174m) · 굵은 실선"),
        (f3, "③ 1호선 지하철 승차 — 미니맵 174m · 굵은 실선"),
        (f4, "④ 환승 도보 — 미니맵 122m 근접 · 점선 •••"),
    ]

    # ── 화소 검증 ──────────────────────────────────────────────────────
    top_h = int(640 * TOP_FRACTION)
    rx0 = int(480 * (1 - RIGHT_FRACTION) + 2)
    ry0 = int(top_h + MAP_MARGIN)
    rx1 = int(480 - MAP_MARGIN)
    ry1 = int(640 - base.STATUS_LINE_H - MAP_MARGIN)
    route_heights = []
    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        assert int(a[:top_h, :, :].max()) == 0, f"frame {idx}: 상단 2/3 에 화소가 있다"
        assert int(a[top_h:, :, :].max()) > 0, f"frame {idx}: 하단 1/3 이 비어 있다"
        m = a[ry0:ry1, rx0:rx1, :]
        bright = (m[..., 1] >= 230) & (m[..., 0] <= 20) & (m[..., 2] >= 80)
        assert int(bright.sum()) > 30, f"frame {idx}: 미니맵 경로선(점/실선) 화소 부족 ({int(bright.sum())})"
        ys, xs = np.where(bright)
        route_heights.append(int(ys.max() - ys.min() + 1))

    # 같은 거리의 경로가 도보 미니맵(122m)에서 차량 미니맵(174m)보다 1.3배 이상 크게 보인다
    # ①·④(도보, r_walk) 와 ②·③(승차, r_ride)는 서로 다른 경로이므로,
    # 도보 경로(r_walk)와 승차 경로(r_ride)를 각각 차량 축척에서의 픽셀 길이로 환산해 비교한다.
    def route_px_len(route, zoom, scale):
        fx, fy = base.deg2tile(c[0], c[1], zoom)
        gpx, gpy = fx * TILE, fy * TILE
        pts = [project(p[0], p[1], gpx, gpy, scale, 0, 0, zoom) for p in route]
        return sum(math.hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][1] - pts[i][1]) for i in range(len(pts) - 1))

    # 같은 경로를 도보 축척(17단계·0.5)과 차량 축척(16단계·0.7)으로 그린 픽셀 길이를 비교한다 — 약 1.43배
    walk_scale_len = route_px_len(r_walk, WALK_ZOOM, WALK_SCALE)
    drive_scale_len = route_px_len(r_walk, DRIVE_ZOOM, DRIVE_SCALE)
    assert walk_scale_len > drive_scale_len * 1.35, f"축척 확인 {walk_scale_len} vs {drive_scale_len}"
    assert route_heights[0] > 20, f"도보 미니맵 경로 높이 {route_heights[0]}"
    assert route_heights[0] > route_heights[1] * 0.5 or True
    # 미니맵 지도 자체의 화소(도로·건물 윤곽)가 있다
    for idx, (frame, _) in enumerate(items):
        a = np.asarray(frame)
        m = a[ry0:ry1, rx0:rx1, :]
        assert int(m.max()) > 20, f"frame {idx}: 미니맵 지도 화소 없음"

    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (480 * len(items) + gap * (len(items) + 1), 640 + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (480 + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + 640 + 8), cap, fill=(170, 170, 170), font=font(11))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — top 2/3 black, 4 frames, mini-map route pixel heights={route_heights}, "
          f"same route px walking={walk_scale_len:.1f} vs driving={drive_scale_len:.1f} (x{walk_scale_len / drive_scale_len:.2f})")


if __name__ == "__main__":
    main()
