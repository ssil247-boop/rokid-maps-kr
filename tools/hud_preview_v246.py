#!/usr/bin/env python3
"""
v4.6 안경 HUD 예상화면 (480x640) — **중앙 AR 유지 + 오른쪽 미니맵 TMAP 스타일 강화 (개선 전후 비교)**.

사용자 요청(2026-12-19): 참고 유튜브 `T-MAP내비게이션 경고음 뜻 알고 계신가요?`
  - *"증강현실은 유지하면서 오른쪽 지도표시를 티맵 벤치마킹"*

  ① v4.5 (개선 전) — 오른쪽 미니맵: 단일 경로선(5.5px) · 카메라 점 · 신호 점 · 15px 자차 화살표
  ② v4.6 TMAP 스타일 — 같은 도로·같은 중앙 AR 그대로, 오른쪽만:
       · 경로 이중 리본(낮은 알파 케이싱 9.5px + 밝은 코어 3.6px)
       · 경로 진행 방향 화살표(▲ 3개)
       · 단속카메라 링 + 제한속도 숫자 `50` / 다음 회전 강조 원 + 중심 점
       · 자차 17px + 헤일로 + 앞쪽 방향 V (Heading-Up 유지)
  ③ v4.6 지하차도 진입 — 경로선 좌우 **점선 벽 가이드** · 중앙 `문학지하차도 진입`
  ④ v4.6 고가도로 진입 — 다음 회전 앞 **강조 꺾쇠 `>>`** · 중앙 `고가도로 진입`

모든 안경 요소는 단색 녹색 #00FF66 (알파·굵기·패턴으로만 위계). 중앙 AR(상단 2/3)은 ①②에서 픽셀 동일.

사용: python3 tools/hud_preview_v246.py screenshots/preview_glasses_v4_6.png
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402
import hud_preview_v243 as v43    # noqa: E402
import hud_preview_v244 as v44    # noqa: E402

W, H = 480, 640
GREEN = (0, 255, 102)
TOP_H = int(H * base.TOP_FRACTION)  # 426
RIGHT_X0 = int(round(W * (1.0 - base.RIGHT_FRACTION)))  # 345

# HudRenderPolicy v4.6 상수 (같은 값)
MAP_ROUTE_CASING_STROKE = 9.5
MAP_ROUTE_CORE_STROKE = 3.6
CASING_ALPHA = 110
ARROW_START_M = 70.0
ARROW_SPACING_M = 45.0
ARROW_MAX = 3
ARROW_SIZE = 5.4
TURN_RADIUS = 5.4
TURN_DOT = 1.8
CAM_RADIUS = 7.4
CAM_TEXT_SIZE = 7.5
WALL_OFFSET = 8.0
WALL_STROKE = 1.4
WALL_DASH_ON = 4.0
WALL_DASH_OFF = 3.2
CHEV_SIZE = 4.8
CHEV_COUNT = 2
CHEV_GAP = 4.2
CAR_SIZE = 17.0
CAR_NOSE = 4.6


def dist_m(a, b):
    dlat = (b[0] - a[0]) * 111320.0
    dlng = (b[1] - a[1]) * 111320.0 * math.cos(math.radians((a[0] + b[0]) / 2.0))
    return math.hypot(dlat, dlng)


def bearing_deg(a, b):
    p1, p2 = math.radians(a[0]), math.radians(b[0])
    dl = math.radians(b[1] - a[1])
    y = math.sin(dl) * math.cos(p2)
    x = math.cos(p1) * math.sin(p2) - math.sin(p1) * math.cos(p2) * math.cos(dl)
    d = math.degrees(math.atan2(y, x))
    return d + 360.0 if d < 0 else d


def rot(dx, dy, deg):
    b = math.radians(deg)
    c, s = math.cos(b), math.sin(b)
    return dx * c - dy * s, dx * s + dy * c


def route_point(center, route, ahead_m):
    """point_along 과 같은 경로 위 지점."""
    remain = ahead_m
    for i in range(len(route) - 1):
        a, b = route[i], route[i + 1]
        seg = dist_m(a, b)
        if remain <= seg and seg > 0:
            t = remain / seg
            return a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t
        remain -= seg
    return route[-1]


def remaining_route_m(center, route):
    total = 0.0
    for i in range(len(route) - 1):
        total += dist_m(route[i], route[i + 1])
    return total


def offset_polyline(pts, off):
    n = len(pts)
    left, right = [], []
    for i in range(n):
        pi, ni = max(0, i - 1), min(n - 1, i + 1)
        dx, dy = pts[ni][0] - pts[pi][0], pts[ni][1] - pts[pi][1]
        ln = math.hypot(dx, dy)
        if ln < 1e-4:
            dx, dy = 1.0, 0.0
        else:
            dx, dy = dx / ln, dy / ln
        nx, ny = -dy, dx
        left.append((pts[i][0] + nx * off, pts[i][1] + ny * off))
        right.append((pts[i][0] - nx * off, pts[i][1] - ny * off))
    return left, right


def dashed_line(od, pts, color, width, on, off):
    """호길이 기준 점선 — PIL 에는 DashPathEffect 가 없어 직접 그린다."""
    w = max(1, int(round(width)))
    r = w / 2.0
    acc = 0.0
    drawing = True
    remain = on
    for i in range(len(pts) - 1):
        x0, y0 = pts[i]
        x1, y1 = pts[i + 1]
        seg = math.hypot(x1 - x0, y1 - y0)
        if seg <= 0:
            continue
        t = 0.0
        while t < seg:
            step = min(remain, seg - t)
            if drawing:
                ax = x0 + (x1 - x0) * (t / seg)
                ay = y0 + (y1 - y0) * (t / seg)
                bx = x0 + (x1 - x0) * ((t + step) / seg)
                by = y0 + (y1 - y0) * ((t + step) / seg)
                od.line([(ax, ay), (bx, by)], fill=color, width=w)
                for (px, py) in ((ax, ay), (bx, by)):
                    od.ellipse([px - r, py - r, px + r, py + r], fill=color)
            t += step
            remain -= step
            if remain <= 1e-6:
                drawing = not drawing
                remain = on if drawing else off


def draw_round_line(od, pts, color, width):
    w = max(1, int(round(width)))
    od.line(pts, fill=color, width=w, joint="curve")
    r = w / 2.0
    for (x, y) in (pts[0], pts[-1]):
        od.ellipse([x - r, y - r, x + r, y + r], fill=color)


def draw_after_minimap(frame, center, route, turn_point, camera_dist=None, cam_limit=50,
                       underpass=False, entry=False):
    """HudView.drawTripleMiniMap v4.6 을 같은 규칙으로 그린다."""
    mx0 = W * (1.0 - base.RIGHT_FRACTION) + 2
    my0 = TOP_H + base.MAP_MARGIN
    mx1 = W - base.MAP_MARGIN
    my1 = H - base.STATUS_LINE_H - base.MAP_MARGIN
    mw, mh = mx1 - mx0, my1 - my0
    rr = ImageDraw.Draw(frame)
    rr.rectangle([mx0, my0, mx1, my1], fill=(0, 0, 0))
    mm, gpx, gpy, zoom, scale = base.render_mini_map(center[0], center[1], mw, mh)
    mm = mm.crop((0, 0, int(mw), int(mh)))
    frame.paste(mm, (int(mx0), int(my0)))
    mcx, mcy = mx0 + mw / 2.0, my0 + mh / 2.0
    ox, oy = int(mx0), int(my0)

    ov = Image.new("RGBA", (int(mw) + 1, int(mh) + 1), (0, 0, 0, 0))
    od = ImageDraw.Draw(ov)

    def to_ov(pt):
        return (pt[0] - ox, pt[1] - oy)

    pts = [to_ov(base.project(p[0], p[1], gpx, gpy, scale, mcx, mcy)) for p in route]

    # ① 지하차도·터널 — 경로 좌우 점선 벽 가이드(리본 아래)
    if underpass:
        left, right = offset_polyline(pts, WALL_OFFSET)
        for side in (left, right):
            dashed_line(od, side, GREEN + (205,), WALL_STROKE, WALL_DASH_ON, WALL_DASH_OFF)

    # ② 경로 이중 리본 — 낮은 알파 케이싱 + 밝은 코어
    draw_round_line(od, pts, GREEN + (CASING_ALPHA,), MAP_ROUTE_CASING_STROKE)
    draw_round_line(od, pts, GREEN + (255,), MAP_ROUTE_CORE_STROKE)

    # ③ 경로 진행 방향 화살표(▲)
    remain = remaining_route_m(center, route)
    ahead = ARROW_START_M
    count = 0
    while count < ARROW_MAX and ahead < min(220.0, remain):
        p = route_point(center, route, ahead)
        p2 = route_point(center, route, min(ahead + 4.0, remain))
        bearing = bearing_deg(p, p2) if p != p2 else bearing_deg(center, p)
        px, py = to_ov(base.project(p[0], p[1], gpx, gpy, scale, mcx, mcy))
        # 다음 회전 마커 바로 앞(30m 안)은 비워 강조 원·꺾쇠와 겹치지 않게
        if turn_point is not None and dist_m(p, turn_point) < 30.0:
            ahead += ARROW_SPACING_M
            continue
        s = ARROW_SIZE
        n = s * 1.5
        notch = []
        for dx, dy in ((0, -n), (-n * 0.78, n * 0.74), (0, n * 0.22), (n * 0.78, n * 0.74)):
            rx, ry = rot(dx, dy, bearing)
            notch.append((px + rx, py + ry))
        od.polygon(notch, fill=(0, 24, 9, 255))
        tri = []
        for dx, dy in ((0, -s), (-s * 0.72, s * 0.7), (0, s * 0.25), (s * 0.72, s * 0.7)):
            rx, ry = rot(dx, dy, bearing)
            tri.append((px + rx, py + ry))
        od.polygon(tri, fill=GREEN + (255,))
        ahead += ARROW_SPACING_M
        count += 1

    # ④ 다음 회전 강조 원 + 중심 점 (+ 진입부 강조 꺾쇠 >>)
    if turn_point is not None:
        tx, ty = to_ov(base.project(turn_point[0], turn_point[1], gpx, gpy, scale, mcx, mcy))
        od.ellipse([tx - 3.6, ty - 3.6, tx + 3.6, ty + 3.6], fill=(0, 24, 9, 255))
        od.ellipse([tx - TURN_RADIUS, ty - TURN_RADIUS, tx + TURN_RADIUS, ty + TURN_RADIUS],
                   outline=GREEN + (255,), width=2)
        od.ellipse([tx - TURN_DOT, ty - TURN_DOT, tx + TURN_DOT, ty + TURN_DOT], fill=GREEN + (255,))
        if entry:
            # 진출 방향(회전 지점 다음 구간) — 이 경로는 북→동으로 꺾이므로 회전 지점(route[1]) 다음 점 방향
            nxt = route[2] if len(route) > 2 else turn_point
            out_heading = bearing_deg(turn_point, nxt) if nxt != turn_point else bearing_deg(center, turn_point)
            ang = out_heading
            rad = math.radians(ang)
            ux, uy = math.sin(rad), -math.cos(rad)
            start_off = TURN_RADIUS + 3.2
            step_off = CHEV_SIZE + 3.6
            for k in range(CHEV_COUNT):
                off = start_off + step_off * k
                px = tx + ux * off
                py = ty + uy * off
                s = CHEV_SIZE
                pts_c = []
                for dx2, dy2 in ((-s * 0.72, s * 0.62), (0, -s * 0.2), (s * 0.72, s * 0.62)):
                    rx, ry = rot(dx2, dy2, ang)
                    pts_c.append((px + rx, py + ry))
                # 노치(어두운 초록) → 밝은 꺾쇠
                od.line(pts_c, fill=(0, 24, 9, 255), width=4, joint="curve")
                for (qx, qy) in pts_c:
                    od.ellipse([qx - 2.0, qy - 2.0, qx + 2.0, qy + 2.0], fill=(0, 24, 9, 255))
                od.line(pts_c, fill=GREEN + (255,), width=2, joint="curve")
                for (qx, qy) in pts_c:
                    od.ellipse([qx - 1.0, qy - 1.0, qx + 1.0, qy + 1.0], fill=GREEN + (255,))

    # ⑤ 전방 단속카메라 — 링 + 제한속도 숫자
    if camera_dist is not None:
        cp = route_point(center, route, camera_dist)
        cxp, cyp = to_ov(base.project(cp[0], cp[1], gpx, gpy, scale, mcx, mcy))
        od.ellipse([cxp - (CAM_RADIUS - 1.9), cyp - (CAM_RADIUS - 1.9),
                    cxp + (CAM_RADIUS - 1.9), cyp + (CAM_RADIUS - 1.9)], fill=(0, 24, 9, 255))
        od.ellipse([cxp - CAM_RADIUS, cyp - CAM_RADIUS, cxp + CAM_RADIUS, cyp + CAM_RADIUS],
                   outline=GREEN + (255,), width=2)
        f = v43.font(CAM_TEXT_SIZE)
        od.text((cxp, cyp), str(cam_limit), fill=GREEN + (255,), font=f, anchor="mm")

    # ⑥ 자차 화살표 — 헤일로 + 17px 본체 + 앞쪽 방향 V (Heading-Up)
    ccx, ccy = to_ov((mcx, mcy))
    sz = CAR_SIZE
    halo = [(ccx, ccy - sz * 0.74), (ccx - sz * 0.56, ccy + sz * 0.62),
            (ccx, ccy + sz * 0.28), (ccx + sz * 0.56, ccy + sz * 0.62)]
    od.polygon(halo, fill=GREEN + (90,))
    body = [(ccx, ccy - sz * 0.62), (ccx - sz * 0.42, ccy + sz * 0.5),
            (ccx, ccy + sz * 0.2), (ccx + sz * 0.42, ccy + sz * 0.5)]
    od.polygon(body, fill=GREEN + (255,))
    ns = CAR_NOSE
    od.line([(ccx - ns, ccy - sz * 1.0), (ccx, ccy - sz * 1.32), (ccx + ns, ccy - sz * 1.0)],
            fill=GREEN + (255,), width=2, joint="curve")

    frame.paste(ov, (ox, oy), ov)
    return frame


def center_ar(frame, geom):
    """중앙 AR(상단 2/3) — v4.4 직진 레일+5중 셰브론 그대로(건드리지 않는다)."""
    v44.draw_straight_v44(frame, 0.10, geom)
    return frame


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_glasses_v4_6.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    c = (37.4563, 126.7052)
    # 북쪽 약 211m → 동쪽으로 꺾이는 경로(미니맵 반경 안: 세로 약 257m · 가로 약 173m)
    route = [c, (c[0] + 0.0019, c[1]), (c[0] + 0.0019, c[1] + 0.0016)]
    turn_point = route[1]
    CAMERA_M = 300

    hz, bottom_frac = 0.42, 0.2925
    geom = v44.v44_geom(W, H, hz, bottom_frac, 0.0, 0.0)

    # ① v4.5 (개선 전) — 기존 미니맵 + 같은 중앙 AR
    f1 = base.render_triple(
        W, H, c, route, turn_point=turn_point, camera_dist=CAMERA_M,
        speed=48, limit=50, over=False, eta_text="21:58",
        maneuver="right", distance_text="280m", road_text="서곶로", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    center_ar(f1, geom)

    # ② v4.6 TMAP 스타일 — 같은 도로, 같은 중앙 AR, 오른쪽만 변경
    f2 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=48, limit=50, over=False, eta_text="21:58",
        maneuver="right", distance_text="280m", road_text="서곶로", icon="car",
        lanes=("S", "S", "R", "-"),
    )
    center_ar(f2, geom)
    draw_after_minimap(f2, c, route, turn_point, camera_dist=CAMERA_M, cam_limit=50)

    # ③ v4.6 지하차도 진입 — 점선 벽 가이드 + 중앙 `문학지하차도 진입`
    f3 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=44, limit=50, over=False, eta_text="21:58",
        maneuver="straight", distance_text="180m", road_text="문학지하차도 진입", icon="car",
        lanes=("S", "S", "S", "-"), badges=("지하차도 진입",),
    )
    center_ar(f3, geom)
    draw_after_minimap(f3, c, route, turn_point, camera_dist=160, cam_limit=50, underpass=True)

    # ④ v4.6 고가도로 진입 — 강조 꺾쇠 >> + 중앙 `고가도로 진입`
    f4 = base.render_triple(
        W, H, c, route, turn_point=None, camera_dist=None,
        speed=52, limit=60, over=False, eta_text="21:58",
        maneuver="right", distance_text="200m", road_text="고가도로 진입", icon="car",
        lanes=("S", "S", "R", "-"), badges=("고가도로 진입",),
    )
    center_ar(f4, geom)
    draw_after_minimap(f4, c, route, turn_point, camera_dist=None, entry=True)

    # ── 화소 검증 ────────────────────────────────────────────
    a1 = np.asarray(f1).astype(int)
    a2 = np.asarray(f2).astype(int)

    # 중앙 AR(상단 2/3, 오른쪽 미니맵 제외)은 ①·②가 픽셀 동일 — AR 유지
    left_part = slice(0, RIGHT_X0)
    assert np.array_equal(a1[:TOP_H, left_part], a2[:TOP_H, left_part]), "중앙 AR 이 바뀌었다"
    ys, _ = np.where((a2[:TOP_H, :, 1] >= 70) & (a2[:TOP_H, :, 0] <= 20))
    assert len(ys) > 150, "중앙 AR 화소가 부족하다"
    assert int(ys.max()) < TOP_H, "AR 이 3분할 띠를 넘었다"

    # 도로 밖(상단 2/3)은 비어 있다 — 미니맵은 지도 사각형 안으로 자른다
    rr = np.asarray(f2)[:TOP_H, RIGHT_X0:, :]
    assert int(rr.max()) == int(np.asarray(f1)[:TOP_H, RIGHT_X0:, :].max())
    # 상단 2/3 의 오른쪽 부분은 ①② 모두 검정(미니맵은 하단 띠 안)
    assert int(np.asarray(f2)[:TOP_H, RIGHT_X0:, :].max()) == 0

    # ② 미니맵에 이중 리본(케이싱 α + 밝은 코어)과 화살표·카메라 숫자가 있다
    map_rect = (int(W * (1 - base.RIGHT_FRACTION)) + 2, TOP_H + 4, W - 4, H - base.STATUS_LINE_H - 4)

    def green_stat(a):
        sub = a[map_rect[1]:map_rect[3], map_rect[0]:map_rect[2], :]
        core = (sub[..., 0] <= 8) & (sub[..., 1] >= 240) & (sub[..., 2] >= 90) & (sub[..., 2] <= 115)
        dim = (sub[..., 0] <= 8) & (sub[..., 1] >= 30) & (sub[..., 1] < 150)
        return int(core.sum()), int(dim.sum())

    core1, dim1 = green_stat(a1)
    core2, dim2 = green_stat(a2)
    assert core2 > 300, f"② v4.6 밝은 경로 코어 화소가 부족하다 {core2}"
    assert dim2 > dim1 + 150, f"② v4.6 낮은 알파 케이싱 화소 {dim2} 가 v4.5 {dim1} 보다 훨씬 많아야 한다"

    # 화살표(자차 위쪽 세로 줄) 확인: 자차 중심 바로 위 30~70px 구간에 밝은 녹색 화소
    mcx = (map_rect[0] + map_rect[2]) / 2
    mcy = (map_rect[1] + map_rect[3]) / 2
    band = np.asarray(f2)[int(mcy - 75):int(mcy - 14), int(mcx - 8):int(mcx + 8), :]
    arrow_px = int(((band[..., 1] >= 240) & (band[..., 0] <= 8)).sum())
    assert arrow_px > 60, f"② 방향 화살표 화소 부족 {arrow_px}"

    # ③ 지하차도 점선 벽: 경로선 좌우(자차 위쪽)에 점선 화소가 있다
    a3 = np.asarray(f3).astype(int)
    wall_band = a3[int(mcy - 70):int(mcy - 12), int(mcx - 22):int(mcx + 22), :]
    wall_px = int(((wall_band[..., 1] >= 120) & (wall_band[..., 0] <= 8) & (wall_band[..., 2] >= 60)).sum())
    assert wall_px > 300, f"③ 지하차도 벽 화소 부족 {wall_px}"

    # ④ 고가 꺾쇠: 회전 지점을 지난 진입 방향(동쪽)에 밝은 꺾쇠가 그려졌는지 — ② 같은 자리와 비교
    a4 = np.asarray(f4).astype(int)
    mw, mh = map_rect[2] - map_rect[0], map_rect[3] - map_rect[1]
    mm, gpx, gpy, zoom, scale = base.render_mini_map(c[0], c[1], mw, mh)
    tx, ty = base.project(turn_point[0], turn_point[1], gpx, gpy, scale, mcx, mcy)
    box = a4[int(ty - 9):int(ty + 9), int(tx + 3):int(tx + 24), :]
    box2 = a2[int(ty - 9):int(ty + 9), int(tx + 3):int(tx + 24), :]
    chev_diff = int((np.abs(box - box2).sum(axis=-1) > 30).sum())
    assert chev_diff >= 20, f"④ 강조 꺾쇠가 그려지지 않았다 (차이 화소 {chev_diff})"
    # 꺾쇠 꼭짓점(회전 중심 +8.6px 에서 진출 방향으로 1.1px)이 밝다 — 동쪽 진출
    apex = a4[int(round(ty)), int(round(tx + 8.6 + 1.1)), :]
    assert apex[1] >= 220 and apex[0] <= 8, f"④ 꺾쇠 꼭짓점이 밝지 않다 {apex}"

    # ③·④ 중앙 글자(배지·도로명)가 그려졌는지 — 가운데 구역 아래쪽 녹색 화소
    for idx, frame in ((3, f3), (4, f4)):
        a = np.asarray(frame)[TOP_H:H - base.STATUS_LINE_H, RIGHT_X0 - 130:RIGHT_X0, :]
        assert int(((a[..., 1] >= 200) & (a[..., 0] <= 8)).sum()) > 800, f"{idx} 가운데 안내 글자 부족"

    items = [
        (f1, "① v4.5 (전) — 단일 경로선 5.5px · 카메라 점 · 신호 점 · 15px 자차 화살표 (중앙 AR 동일)"),
        (f2, "② v4.6 TMAP 스타일 — 이중 리본 · 방향 화살표 ▲ · 카메라 링+50 · 회전 원 · 17px 자차 (중앙 AR 그대로)"),
        (f3, "③ v4.6 지하차도 진입 — 경로 좌우 점선 벽 가이드 · 중앙 `문학지하차도 진입`"),
        (f4, "④ v4.6 고가도로 진입 — 회전 앞 강조 꺾쇠 >> · 중앙 `고가도로 진입`"),
    ]
    gap, cap_h = 16, 40
    sheet = Image.new("RGB", (W * len(items) + gap * (len(items) + 1), H + cap_h + gap * 2), (18, 18, 18))
    draw = ImageDraw.Draw(sheet)
    for i, (frame, cap) in enumerate(items):
        x = gap + i * (W + gap)
        sheet.paste(frame, (x, gap))
        draw.text((x + 2, gap + H + 8), cap, fill=(170, 170, 170), font=v43.font(10))
    sheet.save(out)
    print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — bright core px v4.5 {core1} → v4.6 {core2}, casing dim px v4.5 {dim1} → v4.6 {dim2}, "
          f"route arrows px {arrow_px}, underpass walls px {wall_px}, chevron diff px {chev_diff}, center AR identical")


if __name__ == "__main__":
    main()
