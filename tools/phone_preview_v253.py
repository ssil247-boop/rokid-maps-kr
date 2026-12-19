#!/usr/bin/env python3
"""
v5.3 폰 앱 예상화면 (네이버지도 UX 벤치마킹) — 3장

  preview_phone_v5_3_place.png   — ① 검색 → 장소 목록 → 장소 바텀시트(이름·유형·거리·`출발`/`도착`/`공유`)
  preview_phone_v5_3_routes.png  — ② 경로 비교 — 4개 이동수단 칩(예상 시간) · 지도 경로 말풍선 ·
                                     하단 가로 카드 `실시간 추천` / `무료우선` / `큰길` · `길안내 시작`
  preview_phone_v5_3_transit.png — ③ 대중교통 — 큰 총 소요시간 카드 · 필터 칩(전체/최단시간/최소환승/버스만/지하철만) ·
                                     구간별 배지·시간·요금 · 승차 배너(`시청앞 정류장 · 72번 버스 탑승`) ·
                                     정거장 남음(`현재 남동구청 정류장 · 3정거장 남음`)

예시 장소·좌표는 공개 좌표만 쓴다(인천광역시청 37.4563, 126.7052 · 서울역 37.5547, 126.9707).
사용: python3 tools/phone_preview_v253.py [out_dir]
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import phone_preview_v238 as v38  # noqa: E402
import phone_preview_v240 as v40  # noqa: E402
import phone_preview_v246 as v46  # noqa: E402

W, H = v38.W, v38.H
BG = (18, 18, 18)
ACCENT = (0, 230, 118)
BLUE = (21, 101, 192)
BLUE_L = (187, 222, 251)
CARD = (24, 28, 33)
CARD_HI = (18, 34, 52)
TXT = (255, 255, 255)
MUTED = (144, 164, 174)
S = W / 390.0


def dp(v):
    return int(round(v * S))


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v40.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def rounded(d, box, r, fill=None, outline=None, width=2):
    d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def map_base():
    img = Image.new("RGB", (W, H), v38.BG_MAP)
    d = ImageDraw.Draw(img)
    v38.draw_map(d)
    return img, d


def pin(d, x, y, col=(229, 57, 53), label=None):
    r = dp(34)
    d.ellipse([x - r, y - r * 2.1, x + r, y - r * 0.1], fill=col)
    d.polygon([(x - r * 0.55, y - r * 0.45), (x + r * 0.55, y - r * 0.45), (x, y + dp(8))], fill=col)
    d.ellipse([x - r * 0.38, y - r * 1.78, x + r * 0.38, y - r * 1.02], fill=(255, 255, 255))
    if label:
        w = int(d.textlength(label, font=v40.font(dp(11)))) + dp(20)
        rounded(d, [x - w // 2, y + dp(12), x + w // 2, y + dp(12) + dp(26)], dp(8), fill=(255, 255, 255, 255))
        text(d, (x, y + dp(25)), label, dp(11), (33, 33, 33), anchor="mm", bold=True)


def top_route_bar(d, origin="인천광역시청", dest="서울역"):
    x0, x1 = dp(10), W - dp(10)
    top, bot = dp(12), dp(104)
    rounded(d, [x0, top, x1, bot], dp(18), fill=(22, 26, 30, 245), outline=(52, 60, 66, 255), width=2)
    d.ellipse([x0 + dp(14), top + dp(14), x0 + dp(28), top + dp(28)], outline=(0, 200, 83), width=4)
    text(d, (x0 + dp(38), top + dp(21)), origin, dp(15), TXT, anchor="lm", bold=True)
    d.ellipse([x0 + dp(14), top + dp(46), x0 + dp(28), top + dp(60)], outline=(229, 57, 53), width=4)
    text(d, (x0 + dp(38), top + dp(53)), dest, dp(15), TXT, anchor="lm", bold=True)
    text(d, (x1 - dp(26), top + dp(46)), "×", dp(16), (176, 190, 197), anchor="mm", bold=True)
    return (x0, top, x1, bot)


def mode_chips(d, y, active, items):
    """이동수단 칩 4개 — 대중교통 · 차량 · 도보 · 자전거 (예상 시간 포함)."""
    x = dp(10)
    boxes = {}
    for i, (lab, t) in enumerate(items):
        on = i == active
        w = (W - dp(20)) // 4
        box = [x, y, x + w - dp(4), y + dp(46)]
        rounded(d, box, dp(23), fill=BLUE if on else (34, 40, 46, 240),
                outline=None if on else (60, 70, 78, 255), width=2)
        text(d, ((box[0] + box[2]) // 2, y + dp(15)), lab, dp(11), TXT if on else (200, 210, 216), anchor="mm",
             bold=on)
        text(d, ((box[0] + box[2]) // 2, y + dp(32)), t, dp(10.5), (255, 255, 255) if on else (144, 164, 174),
             anchor="mm", bold=on)
        boxes[lab] = box
        x += w
    return boxes


MODE_ITEMS = [("대중교통", "2시간 52분"), ("차량", "1시간 42분"), ("도보", "9시간 10분"), ("자전거", "3시간 15분")]


# ─────────────────────────────────────────────────────────────────────────────
# ① 장소 바텀시트
# ─────────────────────────────────────────────────────────────────────────────

def render_place_panel():
    img, d = map_base()
    # 지도 위 장소 핀 + 이름
    px, py = W // 2, dp(300)
    pin(d, px, py, label="인천광역시청")
    # 상단 검색 바
    x0, x1 = dp(10), W - dp(10)
    rounded(d, [x0, dp(14), x1, dp(14) + dp(52)], dp(18), fill=(22, 26, 30, 245), outline=(52, 60, 66, 255), width=2)
    text(d, (x0 + dp(18), dp(14) + dp(26)), "〈", dp(16), (200, 210, 216), anchor="lm", bold=True)
    text(d, (x0 + dp(46), dp(14) + dp(26)), "인천광역시청", dp(16), TXT, anchor="lm", bold=True)
    text(d, (x1 - dp(24), dp(14) + dp(26)), "×", dp(15), (176, 190, 197), anchor="mm", bold=True)

    # 하단 시트
    top = dp(432)
    rounded(d, [0, top, W, H], dp(26), fill=(18, 22, 26, 252))
    d.rounded_rectangle([W // 2 - dp(22), top + dp(10), W // 2 + dp(22), top + dp(14)], radius=dp(2),
                        fill=(96, 106, 114))
    text(d, (dp(18), top + dp(52)), "인천광역시청", dp(20), TXT, anchor="lm", bold=True)
    # 닫기 원형 버튼
    d.ellipse([W - dp(58), top + dp(34), W - dp(18), top + dp(74)], fill=(37, 43, 49))
    text(d, (W - dp(38), top + dp(53)), "×", dp(15), (176, 190, 197), anchor="mm", bold=True)
    text(d, (dp(18), top + dp(94)), "관공서 · 1.2km", dp(14), (176, 190, 197), anchor="lm")
    text(d, (dp(18), top + dp(120)), "인천 남동구 정각로 29", dp(12), (120, 144, 156), anchor="lm")

    # 출발 / 도착 / 공유 버튼
    by0, by1 = top + dp(150), top + dp(150) + dp(48)
    bw = (W - dp(36) - dp(16)) // 3
    specs = [("출발", (227, 242, 253), (21, 101, 192), None),
             ("도착", BLUE, (255, 255, 255), None),
             ("공유", (236, 239, 241), (55, 71, 79), None)]
    boxes = {}
    for i, (lab, bg, fg, _) in enumerate(specs):
        bx = dp(18) + i * (bw + dp(8))
        rounded(d, [bx, by0, bx + bw, by1], dp(14), fill=bg)
        text(d, (bx + bw // 2, (by0 + by1) // 2), lab, dp(15), fg, anchor="mm", bold=True)
        boxes[lab] = (bx, by0, bx + bw, by1)
    text(d, (W // 2, by1 + dp(20)), "`도착`을 누르면 이동수단 선택으로 이동합니다", dp(11), (120, 144, 156), anchor="mm")
    return img, boxes


# ─────────────────────────────────────────────────────────────────────────────
# ② 경로 비교 (실시간 추천 / 무료우선 / 큰길 + 4개 이동수단)
# ─────────────────────────────────────────────────────────────────────────────

def route_callout(d, x, y, title, time_text, hi=False):
    w, h = dp(118), dp(64)
    box = [x - w // 2, y - h // 2, x + w // 2, y + h // 2]
    rounded(d, box, dp(12), fill=BLUE if hi else (255, 255, 255),
            outline=None if hi else (190, 198, 204), width=2)
    text(d, (x, y - dp(13)), title, dp(10.5), (219, 232, 255) if hi else (90, 100, 108), anchor="mm", bold=True)
    text(d, (x, y + dp(10)), time_text, dp(14), (255, 255, 255) if hi else (33, 33, 33), anchor="mm", bold=True)
    return box


def option_card(d, x0, y0, w, h, title, headline, detail, badge=None, compare=None, hi=False):
    box = [x0, y0, x0 + w, y0 + h]
    rounded(d, box, dp(16), fill=CARD_HI if hi else CARD, outline=(47, 128, 237) if hi else (48, 54, 60),
            width=dp(2) if hi else 2)
    text(d, (x0 + dp(12), y0 + dp(17)), title, dp(11.5), (100, 181, 246) if hi else (176, 190, 197),
         anchor="lm", bold=True)
    if badge:
        tw = int(d.textlength(badge, font=v40.font(dp(9.5)))) + dp(12)
        rounded(d, [x0 + w - tw - dp(8), y0 + dp(7), x0 + w - dp(8), y0 + dp(26)], dp(6), fill=BLUE_L)
        text(d, (x0 + w - tw // 2 - dp(8), y0 + dp(16.5)), badge, dp(9.5), (13, 71, 161), anchor="mm", bold=True)
    text(d, (x0 + dp(12), y0 + dp(50)), headline, dp(22), TXT, anchor="lm", bold=True)
    text(d, (x0 + dp(12), y0 + dp(75)), detail, dp(10.5), (207, 216, 220), anchor="lm")
    if compare:
        tw = int(d.textlength(compare, font=v40.font(dp(9.5)))) + dp(12)
        rounded(d, [x0 + dp(12), y0 + dp(88), x0 + dp(12) + tw, y0 + dp(108)], dp(6), fill=(38, 50, 56))
        text(d, (x0 + dp(12) + tw // 2, y0 + dp(98)), compare, dp(9.5), (176, 190, 197), anchor="mm", bold=True)
    return box


def render_routes_panel():
    img, d = map_base()
    # 경로선 3개(공개 좌표 없이 화면용 곡선) — 선택된 추천 경로는 초록 강조, 대안은 회색
    rec = [(120, 1330), (300, 1120), (520, 980), (640, 760), (880, 600), (980, 520)]
    alt1 = [(120, 1330), (420, 1200), (700, 1120), (900, 860), (980, 600), (980, 520)]
    alt2 = [(120, 1330), (260, 1180), (420, 1080), (620, 1040), (820, 760), (980, 520)]
    for pts in (alt1, alt2):
        d.line(pts, fill=(150, 156, 162), width=dp(7), joint="curve")
    d.line(rec, fill=(0, 180, 90), width=dp(11), joint="curve")
    pin(d, 120, 1330, col=(0, 150, 80), label="출발")
    pin(d, 980, 520, col=(229, 57, 53), label="도착")
    callout_boxes = [
        route_callout(d, 560, 760, "실시간 추천", "1시간 42분", hi=True),
        route_callout(d, 720, 1150, "무료우선", "2시간 45분"),
        route_callout(d, 300, 1010, "큰길", "1시간 50분"),
    ]
    top_box = top_route_bar(d, "인천광역시청", "서울역")
    # 4개 이동수단 칩
    chips = mode_chips(d, top_box[3] + dp(8), 1, MODE_ITEMS)
    # 하단 카드
    cy0 = dp(512)
    ch = dp(112)
    cw = dp(150)
    cards = [
        option_card(d, dp(12), cy0, cw, ch, "실시간 추천", "1시간 42분", "124km · 통행료 4,830원", badge="최단시간", hi=True),
        option_card(d, dp(12) + cw + dp(8), cy0, cw, ch, "무료우선", "2시간 45분", "142km · 통행료 0원",
                    compare="비교 +1시간 3분 · +18km"),
        option_card(d, dp(12) + 2 * (cw + dp(8)), cy0, cw, ch, "큰길", "1시간 50분", "126km · 통행료 6,200원",
                    compare="비교 +8분 · +2km"),
    ]
    # 아래 버튼 줄 — 앱과 같은 `길안내 시작`(초록) · `모의주행` · `저장`
    by0, by1 = dp(632), dp(632) + dp(44)
    specs = [("길안내 시작", ACCENT, (0, 0, 0)), ("모의주행", (27, 58, 27), (105, 240, 174)),
             ("저장", (42, 42, 42), (255, 214, 0))]
    bx = dp(12)
    widths = [dp(180), dp(118), dp(64)]
    btn_boxes = {}
    for (lab, bg, fg), bw in zip(specs, widths):
        rounded(d, [bx, by0, bx + bw, by1], dp(12), fill=bg)
        text(d, (bx + bw // 2, (by0 + by1) // 2), lab, dp(13), fg, anchor="mm", bold=True)
        btn_boxes[lab] = (bx, by0, bx + bw, by1)
        bx += bw + dp(6)
    return img, {"chips": chips, "cards": cards, "buttons": btn_boxes, "callouts": callout_boxes}


# ─────────────────────────────────────────────────────────────────────────────
# ③ 대중교통 (큰 총시간 · 필터 · 구간 · 승차 배너 · 정거장 남음)
# ─────────────────────────────────────────────────────────────────────────────

def transit_card(d, x0, y0, w, badge, headline, schedule, segs, hi=False, arrival=None):
    seg_h = dp(18)
    h = dp(38) + dp(54) + dp(24) + len(segs) * seg_h + (dp(21) if arrival else 0) + dp(8)
    rounded(d, [x0, y0, x0 + w, y0 + h], dp(16), fill=CARD_HI if hi else CARD,
            outline=(47, 128, 237) if hi else (48, 54, 60), width=dp(2) if hi else 2)
    text(d, (x0 + dp(14), y0 + dp(16)), ("✓ " if hi else "") + badge, dp(12), (100, 181, 246), anchor="lm", bold=True)
    text(d, (x0 + dp(14), y0 + dp(50)), headline, dp(28), TXT, anchor="lm", bold=True)
    text(d, (x0 + dp(14), y0 + dp(78)), schedule, dp(12.5), (176, 190, 197), anchor="lm")
    y = y0 + dp(95)
    for s, col in segs:
        text(d, (x0 + dp(14), y + seg_h // 2), s, dp(11.5), col, anchor="lm")
        y += seg_h
    if arrival:
        text(d, (x0 + dp(14), y + dp(7)), arrival, dp(11.5), (129, 199, 132), anchor="lm")
    return [x0, y0, x0 + w, y0 + h]


def render_transit_panel():
    img, d = map_base()
    top_box = top_route_bar(d, "인천광역시청", "서울역")
    chips = mode_chips(d, top_box[3] + dp(6), 0, MODE_ITEMS)
    # 필터 칩
    fy = chips["대중교통"][3] + dp(8)
    filters = [("전체 3", True), ("최단시간 3", False), ("최소환승 1", False), ("버스만 1", False), ("지하철만 1", False)]
    fx = dp(10)
    filter_boxes = {}
    for lab, on in filters:
        tw = int(d.textlength(lab, font=v40.font(dp(11)))) + dp(22)
        rounded(d, [fx, fy, fx + tw, fy + dp(28)], dp(14), fill=BLUE if on else (38, 50, 56))
        text(d, (fx + tw // 2, fy + dp(14)), lab, dp(11), TXT if on else (207, 216, 220), anchor="mm", bold=on)
        filter_boxes[lab] = (fx, fy, fx + tw, fy + dp(28))
        fx += tw + dp(6)
    # 카드 1 — 큰 총 소요시간
    y = fy + dp(28) + dp(10)
    c1 = transit_card(
        d, dp(12), y, W - dp(24), "최단시간", "2시간 52분", "오후 6:10 - 오후 7:25 · 15,000원",
        [("도보 240m · 3분", (158, 158, 158)),
         ("버스 3-2 · 인천종합터미널 > 서산공용버스터미널 · 1시간 33분 · 1,500원", (224, 224, 224))],
        hi=True, arrival="승차 정류장 도착: 3분 후 도착")
    y = c1[3] + dp(8)
    c2 = transit_card(
        d, dp(12), y, W - dp(24), "최소환승", "3시간 18분", "오후 6:45 - 오후 10:03 · 18,400원",
        [("도보 180m · 2분", (158, 158, 158)),
         ("버스 M6458 · 센트럴시티터미널 > 서산공용버스터미널 · 1시간 47분", (224, 224, 224))],
    )
    # 하단 — 탑승 중 폰 배너 + 진행 바(정거장 남음)
    by0 = c2[3] + dp(4)
    rounded(d, [dp(12), by0, W - dp(12), H - dp(6)], dp(16), fill=(16, 20, 24), outline=(40, 56, 48), width=2)
    # 승차 배너
    banner = "시청앞 정류장 · 72번 버스 탑승"
    bw = int(d.textlength(banner, font=v40.font(dp(13)))) + dp(30)
    banner_box = [dp(24), by0 + dp(6), dp(24) + bw, by0 + dp(6) + dp(28)]
    rounded(d, banner_box, dp(10), fill=(27, 94, 32))
    text(d, (dp(24) + bw // 2, by0 + dp(20)), banner, dp(13), (185, 246, 202), anchor="mm", bold=True)
    text(d, (W - dp(26), by0 + dp(20)), "폰 상단 배너", dp(10), (120, 144, 156), anchor="rm")
    # 진행 바 라벨/상세
    text(d, (dp(24), by0 + dp(46)), "72번 버스 이동 중", dp(15), (125, 169, 255), anchor="lm", bold=True)
    text(d, (dp(24), by0 + dp(66)), "현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 3정거장 남음", dp(11.5), (199, 210, 218),
         anchor="lm")
    hud_box = [dp(24), by0 + dp(76), W - dp(24), by0 + dp(96)]
    text(d, (dp(24), by0 + dp(86)), "안경 HUD  현재 남동구청 정류장 · 3정거장 남음", dp(12.5), (0, 255, 102), anchor="lm",
         bold=True)
    # 진행 바(간단한 노드 선)
    ty = by0 + dp(106)
    d.line([(dp(30), ty), (W - dp(30), ty)], fill=(74, 80, 88), width=dp(6))
    d.line([(dp(30), ty), (W // 2, ty)], fill=(41, 121, 255), width=dp(6))
    for i, cx in enumerate((dp(30), dp(150), dp(280), W - dp(30))):
        col = (41, 121, 255) if i <= 1 else (38, 42, 48)
        d.ellipse([cx - dp(8), ty - dp(8), cx + dp(8), ty + dp(8)], fill=col, outline=(120, 130, 140), width=2)
    return img, {"chips": chips, "filters": filter_boxes, "cards": [c1, c2], "banner": banner,
                 "banner_box": banner_box, "hud_box": hud_box}


def main():
    out_dir = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_3"
    os.makedirs(out_dir, exist_ok=True)

    p_place, place_boxes = render_place_panel()
    p_routes, routes_meta = render_routes_panel()
    p_transit, transit_meta = render_transit_panel()

    a_place = np.asarray(p_place).astype(int)
    a_routes = np.asarray(p_routes).astype(int)
    a_transit = np.asarray(p_transit).astype(int)

    # ① 장소 시트: 도착 버튼(파랑) · 출발/공유 버튼 · 제목 글자
    dbox = place_boxes["도착"]
    dbox_px = int(((a_place[dbox[1]:dbox[3], dbox[0]:dbox[2], 2] > 150) & (a_place[dbox[1]:dbox[3], dbox[0]:dbox[2], 0] < 60)).sum())
    assert dbox_px > 20000, f"① 도착 버튼(파랑) 화소 부족 {dbox_px}"
    assert place_boxes["출발"][0] < dbox[0] < dbox[2] < place_boxes["공유"][0], "① 버튼 순서 출발·도착·공유 아님"
    white_title = int((a_place[dp(476):dp(498), dp(18):dp(220), :].min(axis=-1) > 200).sum())
    assert white_title > 800, f"① 장소 제목 글자 화소 부족 {white_title}"

    # ② 경로 비교: 선택된 차량 칩(파랑) · 카드 3장(제목·큰 시간) · 첫 카드 강조 테두리
    car_chip = routes_meta["chips"]["차량"]
    chip_px = int(((a_routes[car_chip[1]:car_chip[3], car_chip[0]:car_chip[2], 2] > 150) &
                   (a_routes[car_chip[1]:car_chip[3], car_chip[0]:car_chip[2], 0] < 60)).sum())
    assert chip_px > 15000, f"② 선택된 차량 칩 화소 부족 {chip_px}"
    c0 = routes_meta["cards"][0]
    hi_border = int(((a_routes[c0[1]:c0[3], c0[0]:c0[0] + 5, 2] > 180) & (a_routes[c0[1]:c0[3], c0[0]:c0[0] + 5, 0] < 90)).sum())
    assert hi_border > 300, f"② 선택 카드 테두리 화소 부족 {hi_border}"
    # 큰 시간 글자(흰색)가 카드 안에 충분히
    big_text = int((a_routes[c0[1] + dp(36):c0[1] + dp(66), c0[0] + dp(10):c0[2] - dp(10), :].min(axis=-1) > 200).sum())
    assert big_text > 1500, f"② 카드 큰 소요시간 글자 화소 부족 {big_text}"
    # 지도 말풍선(파랑)이 있다
    cb = routes_meta["callouts"][0]
    cb_px = int(((a_routes[cb[1]:cb[3], cb[0]:cb[2], 2] > 150) & (a_routes[cb[1]:cb[3], cb[0]:cb[2], 0] < 60)).sum())
    assert cb_px > 5000, f"② 실시간 추천 말풍선 화소 부족 {cb_px}"

    # ③ 대중교통: 대중교통 칩(파랑) · 필터 `전체`(파랑) · 카드 큰 시간 · 승차 배너·정거장 남음 글자
    tchip = transit_meta["chips"]["대중교통"]
    tchip_px = int(((a_transit[tchip[1]:tchip[3], tchip[0]:tchip[2], 2] > 150) &
                    (a_transit[tchip[1]:tchip[3], tchip[0]:tchip[2], 0] < 60)).sum())
    assert tchip_px > 15000, f"③ 대중교통 칩 화소 부족 {tchip_px}"
    fb = transit_meta["filters"]["전체 3"]
    f_px = int(((a_transit[fb[1]:fb[3], fb[0]:fb[2], 2] > 150) & (a_transit[fb[1]:fb[3], fb[0]:fb[2], 0] < 60)).sum())
    assert f_px > 2000, f"③ 필터 칩 화소 부족 {f_px}"
    tc0 = transit_meta["cards"][0]
    t_big = int((a_transit[tc0[1] + dp(28):tc0[1] + dp(66), tc0[0] + dp(10):tc0[2] - dp(10), :].min(axis=-1) > 200).sum())
    assert t_big > 1500, f"③ 대중교통 카드 큰 시간 글자 화소 부족 {t_big}"
    # 하단 승차 배너(진한 초록 상자) + 밝은 초록 HUD 글자
    bb = transit_meta["banner_box"]
    banner_band = a_transit[bb[1]:bb[3], bb[0]:bb[2], :]
    green_banner = int(((banner_band[..., 1] >= 80) & (banner_band[..., 1] <= 130) & (banner_band[..., 0] < 70)).sum())
    assert green_banner > 1500, f"③ 승차 배너 화소 부족 {green_banner}"
    hb = transit_meta["hud_box"]
    hud_band = a_transit[hb[1]:hb[3], hb[0]:hb[2], :]
    hud_green = int(((hud_band[..., 1] >= 220) & (hud_band[..., 0] <= 60)).sum())
    assert hud_green > 400, f"③ 안경 HUD 정거장 남음 글자 화소 부족 {hud_green}"

    # 캡션 달아 1장으로 묶지 않고 각각 저장 (브리프: 3장)
    files = {
        "place": os.path.join(out_dir, "preview_phone_v5_3_place.png"),
        "routes": os.path.join(out_dir, "preview_phone_v5_3_routes.png"),
        "transit": os.path.join(out_dir, "preview_phone_v5_3_transit.png"),
    }
    p_place.save(files["place"])
    p_routes.save(files["routes"])
    p_transit.save(files["transit"])
    for k, v in files.items():
        print(f"saved {v} ({W}x{H})")
    print(f"pixel check OK — place(도착 blue {dbox_px}) routes(차량 chip {chip_px}, hi border {hi_border}, big {big_text}) "
          f"transit(대중교통 chip {tchip_px}, filter {f_px}, big {t_big}, banner {green_banner}, hud {hud_green})")


if __name__ == "__main__":
    main()
