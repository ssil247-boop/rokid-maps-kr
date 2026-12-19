#!/usr/bin/env python3
"""
v4.4 폰 앱 예상화면 (1080x1920 세 장면) — **심플 메인 · ⚙️ 드롭다운 · 세부 설정 패널**.

  ① 심플 메인        — 전면 지도 + 상단 `Balni 내비`·⚙️ + 하단 시트(검색창 · 집/회사 · 차량/대중교통/도보 · 길안내 시작/가상 테스트/저장)
  ② ⚙️ 드롭다운       — 메인 우측 상단 ⚙️ 아래 카카오톡 스타일 둥근 흰색 팝업 4줄
                        (⚙️ 세부 설정 · 🔑 API 입력 · 🔄 펌업 (업데이트) · ☕ 후원하기 — 부동산 급매 v1.17 과 동일)
  ③ ⚙️ 설정 · 세부 설정 — 탭 4개(세부 설정/API 입력/펌업/후원) + 새로 들어간 집·회사·경로 / 내 제보·진단 기록
                        (API 키·안경 연결/펌업·후원은 메인에서 옮겨져 각 탭/패널에 있다)

사용: python3 tools/phone_preview_v244.py screenshots/preview_phone_v4_4_main.png screenshots/preview_phone_v4_4_settings.png
  (인자 1 = 심플 메인 + 드롭다운 2장면 시트, 인자 2 = 설정 패널 1장면)
"""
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
SHEET = (18, 22, 26)
SHEET_EDGE = (42, 48, 56)
CARD = (30, 30, 30)
CARD_EDGE = (42, 42, 42)
TXT = (224, 224, 224)
DESC = (117, 117, 117)
ACCENT = (0, 230, 118)
SEARCH_BG = (35, 40, 46)
SHORTCUT_BG = (23, 37, 27)
SHORTCUT_EDGE = (27, 94, 32)
ACCENT_CARD = (18, 48, 28)
ACCENT_EDGE = (0, 150, 80)
POPUP_TXT = (27, 29, 33)

# 390dp 폰 폭 기준 축척(1080px / 390dp ≈ 2.77)
S = W / 390.0


def dp(v):
    return int(round(v * S))


def font(size, bold=False):
    return v38.font(size)


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v40.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def wrap_lines(d, s, size, max_w):
    return v40.wrap_lines(d, s, size, max_w)


def rounded(d, box, radius, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=width)


def draw_gear(d, cx, cy, r, col):
    """설정 톱니바퀴(이모지 글꼴 없이 도형으로) — 원 + 바깥 8개 이빨 + 가운데 구멍."""
    import math
    for k in range(8):
        a = k * math.pi / 4.0
        x0, y0 = cx + math.cos(a) * r * 0.78, cy + math.sin(a) * r * 0.78
        x1, y1 = cx + math.cos(a) * r * 1.16, cy + math.sin(a) * r * 1.16
        d.line([(x0, y0), (x1, y1)], fill=col, width=max(3, int(r * 0.42)))
    d.ellipse([cx - r * 0.82, cy - r * 0.82, cx + r * 0.82, cy + r * 0.82], fill=col)
    d.ellipse([cx - r * 0.36, cy - r * 0.36, cx + r * 0.36, cy + r * 0.36], fill=(31, 36, 41, 255))


# ────────────────────────────────────────────────────────────────────
#  배경: 전면 지도(밝은 OSM 타일 스타일) + 경로선 + 내 위치
# ────────────────────────────────────────────────────────────────────
def draw_main_map():
    img = Image.new("RGB", (W, H), v38.BG_MAP)
    d = ImageDraw.Draw(img)
    v38.draw_map(d)
    # 길안내 경로선(굵은 파란 실선) — 내 위치에서 목적지까지
    route = [(540, 1574), (540, 1330), (540, 900), (760, 900), (760, 600), (760, 430), (1010, 430)]
    d.line(route, fill=(21, 101, 192), width=26, joint="curve")
    for i in range(0, len(route) - 1, 2):
        x1, y1 = route[i]
        x2, y2 = route[i + 1]
        for t in (0.25, 0.75):
            x, y = x1 + (x2 - x1) * t, y1 + (y2 - y1) * t
            d.polygon([(x, y - 12), (x - 10, y + 8), (x + 10, y + 8)], fill=(255, 255, 255))
    # 목적지 핀(인천시청)
    dx, dy = 1010, 430
    d.ellipse([dx - 34, dy - 70, dx + 34, dy - 2], fill=(198, 40, 40))
    d.polygon([(dx - 16, dy - 18), (dx + 16, dy - 18), (dx, dy + 10)], fill=(198, 40, 40))
    d.ellipse([dx - 10, dy - 46, dx + 10, dy - 26], fill=(255, 255, 255))
    # 내 위치 마커(파란 콘)
    v38.draw_user_marker(d, 540, 1574)
    return img


# ────────────────────────────────────────────────────────────────────
# ① 심플 메인 (dropdown=True 면 ② ⚙️ 드롭다운까지)
# ────────────────────────────────────────────────────────────────────
def render_main(dropdown=False):
    img = draw_main_map()
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)

    # 헤더 — 하늘/지도 위에서도 읽히게 연한 어두운 띠
    d.rounded_rectangle([24, 26, W - 24, 26 + dp(84)], radius=dp(22), fill=(16, 20, 24, 205))
    text(d, (46, 40), "Balni 내비", 56, (255, 255, 255, 255), bold=True)
    text(d, (46, 98), "지도 · 길안내", 30, (0, 230, 118, 255))
    # ⚙️ 설정 버튼 (46dp → 127px) — 톱니 대신 '설정' 문구 단추(이모지 글꼴 없음)
    gb = [W - 46 - dp(46), 44, W - 46, 44 + dp(46)]
    rounded(d, gb, dp(12), fill=(31, 36, 41, 240), outline=(52, 59, 66, 255), width=2)
    draw_gear(d, (gb[0] + gb[2]) // 2, (gb[1] + gb[3]) // 2, dp(15), (255, 255, 255, 255))

    # ── 하단 시트 ────────────────────────────────────────────────
    sheet_top = H - dp(392)
    d.rounded_rectangle([0, sheet_top, W, H + dp(40)], radius=dp(22), fill=(18, 22, 26, 250),
                        outline=(42, 48, 56, 255), width=2)
    y = sheet_top + dp(14)

    # 검색창
    sb = [dp(14), y, W - dp(14), y + dp(48)]
    rounded(d, sb, dp(24), fill=(42, 42, 42, 255))
    text(d, (sb[0] + dp(16), (sb[1] + sb[3]) // 2), "장소 또는 주소 검색...", 38, (120, 120, 120, 255), anchor="lm")
    scx, scy = sb[2] - dp(34), (sb[1] + sb[3]) // 2
    d.ellipse([scx - dp(11), scy - dp(12), scx + dp(7), scy + dp(6)], outline=(0, 230, 118, 255), width=5)
    d.line([(scx + dp(4), scy + dp(4)), (scx + dp(13), scy + dp(13))], fill=(0, 230, 118, 255), width=6)
    y = sb[3] + dp(9)

    # 집/회사 원터치 카드
    cw = (W - dp(28) - dp(8)) // 2
    ch = dp(52)
    for i, label in enumerate(["우리집", "회사"]):
        x0 = dp(14) + i * (cw + dp(8))
        rounded(d, [x0, y, x0 + cw, y + ch], dp(14), fill=(23, 37, 27, 240), outline=(27, 94, 32, 255), width=2)
        text(d, (x0 + dp(12), y + dp(8)), label, 38, (255, 255, 255, 255), bold=True)
        text(d, (x0 + dp(12), y + dp(32)), "탭해서 저장", 27, (150, 156, 160, 255))
    y += ch + dp(10)

    # 이동수단 선택 — 차량 · 도보 · 대중교통 (v4.4 메인 상시 노출)
    modes = ["차량", "도보", "대중교통"]
    x0 = dp(14)
    mw = (W - dp(28)) // 3
    for i, label in enumerate(modes):
        on = (i == 0)
        cx = x0 + i * mw + dp(22)
        cy = y + dp(16)
        d.ellipse([cx - dp(11), cy - dp(11), cx + dp(11), cy + dp(11)],
                  outline=(0, 230, 118, 255), width=5, fill=(0, 230, 118, 255) if on else (18, 22, 26, 255))
        if on:
            d.ellipse([cx - dp(4), cy - dp(4), cx + dp(4), cy + dp(4)], fill=(0, 0, 0, 255))
        text(d, (cx + dp(18), cy), label, 38,
             (255, 255, 255, 255) if on else (200, 200, 200, 255), anchor="lm", bold=on)
    y += dp(44)

    # 선택한 목적지 경로 카드
    rc = [dp(14), y, W - dp(14), y + dp(92)]
    rounded(d, rc, dp(16), fill=(18, 48, 28, 250), outline=(0, 150, 80, 255), width=2)
    text(d, (rc[0] + dp(14), rc[1] + dp(10)), "인천시청, 인천 남동구 정각로 29", 38, (255, 255, 255, 255), bold=True)
    text(d, (rc[0] + dp(14), rc[1] + dp(48)), "차량 · 18분 · 5.2km · 추천 도로", 32, (129, 199, 132, 255))
    y = rc[3] + dp(10)

    # 길안내 시작 · 가상 테스트 · 저장 버튼
    bh = dp(46)
    widths = [0.46, 0.32, 0.22]
    labels = [("길안내 시작", (0, 230, 118, 255), (0, 0, 0, 255)), ("가상 테스트", (27, 58, 27, 255), (105, 240, 174, 255)),
              ("저장", (42, 42, 42, 255), (255, 214, 0, 255))]
    bx = dp(14)
    for i, (lab, bgc, fg) in enumerate(labels):
        bw = int((W - dp(28)) * widths[i]) - (dp(6) if i < 2 else 0)
        rounded(d, [bx, y, bx + bw, y + bh], dp(12), fill=bgc)
        text(d, (bx + bw // 2, y + bh // 2), lab, 36 if i == 0 else 33, fg, anchor="mm", bold=(i == 0))
        bx += bw + dp(6)
    y += bh + dp(8)

    # 상태 한 줄
    text(d, (W // 2, y + dp(8)), "지도에서 장소를 검색하세요", 26, (138, 143, 152, 255), anchor="mm")

    # ── ② ⚙️ 드롭다운 (카카오톡 스타일 둥근 흰색 · 4줄) ──────────────
    if dropdown:
        pw = dp(220)                    # 220dp
        rh = dp(50)                     # 줄 높이 50dp
        pad = dp(6)
        px1 = W - 46                     # ⚙️ 버튼 오른쪽 끝에 맞춤
        px0 = px1 - pw
        py0 = gb[3] + dp(6)
        ph = pad * 2 + rh * 4
        # 그림자
        d.rounded_rectangle([px0 + 6, py0 + 10, px1 + 6, py0 + ph + 10], radius=dp(16), fill=(0, 0, 0, 110))
        d.rounded_rectangle([px0, py0, px1, py0 + ph], radius=dp(16), fill=(0, 0, 0, 90))
        rounded(d, [px0, py0, px1, py0 + ph], dp(16), fill=(255, 255, 255, 255))
        items = ["세부 설정", "API 입력", "펌업 (업데이트)", "후원하기"]
        for i, it in enumerate(items):
            cy = py0 + pad + i * rh + rh // 2
            text(d, (px0 + dp(20), cy), it, 42, (27, 29, 33, 255), anchor="lm")

    out = Image.alpha_composite(img.convert("RGBA"), ov).convert("RGB")
    return out


# ────────────────────────────────────────────────────────────────────
# ③ ⚙️ 설정 패널 — 세부 설정 탭
# ────────────────────────────────────────────────────────────────────
TOGGLE_ROWS = [
    ("음성 안내", "회전 안내를 음성으로 읽어 줍니다", True),
    ("도보 중앙 AR 화살표", "발앞 보도에 입체 5중 셰브론 (3.0초 · Ease-In-Out)", True),
    ("차량 중앙 AR 안내", "차선폭 사다리꼴 레일 · 카메라 차선 정렬(v4.4 픽셀 일치)", True),
    ("카메라 보조 AR (코너 보정·실험)", "1.8초마다 안경 카메라로 차선을 읽어 레일 정렬", False),
    ("필요할 때만 차량 AR 켜기", "직진 평상시 숨김 · 회전 250m·차선변경·IC 때만", False),
    ("AR 애니메이션 (스르륵)", "3.0초 주기 사인 Ease-In-Out", True),
]


def render_settings():
    img = Image.new("RGB", (W, H), (18, 18, 18))
    d = ImageDraw.Draw(img)

    # 헤더: 뒤로 + 설정
    back = [dp(10), dp(12), dp(10) + dp(44), dp(12) + dp(44)]
    rounded(d, back, dp(12), fill=(31, 36, 41), outline=(52, 59, 66), width=2)
    text(d, ((back[0] + back[2]) // 2, (back[1] + back[3]) // 2), "←", 46, (255, 255, 255), anchor="mm")
    text(d, (dp(10) + dp(44) + dp(10), (back[1] + back[3]) // 2), "설정", 52, (255, 255, 255), anchor="lm", bold=True)

    # 탭 4개
    tabs = [("세부 설정", True), ("API 입력", False), ("펌업", False), ("후원", False)]
    tx = dp(12)
    tw = (W - dp(24)) // 4
    ty = back[3] + dp(10)
    th = dp(38)
    for i, (lab, on) in enumerate(tabs):
        bx0 = tx + i * tw + dp(3)
        bx1 = tx + (i + 1) * tw - dp(3)
        rounded(d, [bx0, ty, bx1, ty + th], dp(14),
                fill=(0, 230, 118) if on else (34, 39, 45),
                outline=None if on else (52, 59, 66), width=2)
        text(d, ((bx0 + bx1) // 2, ty + th // 2), lab, 31, (0, 0, 0) if on else TXT, anchor="mm", bold=on)

    y = ty + th + dp(16)

    # ── 카드 1: 안경 설정(톱니 행들) ─────────────────────────────
    def section_label(yy, label):
        text(d, (dp(22), yy), label, 26, (158, 158, 158))
        return yy + dp(22)

    y = section_label(y, "안경 설정")
    card_pad = dp(16)
    # 카드 높이: 행 6개(제목+설명) 92dp + 구분선
    row_h = dp(60)
    card_h = card_pad * 2 + row_h * len(TOGGLE_ROWS)
    rounded(d, [dp(12), y, W - dp(12), y + card_h], dp(16), fill=(30, 30, 30), outline=(42, 42, 42), width=2)
    for i, (title, desc, on) in enumerate(TOGGLE_ROWS):
        ry = y + card_pad + i * row_h
        text(d, (dp(28), ry + dp(8)), title, 35, TXT)
        text(d, (dp(28), ry + dp(34)), desc, 23, DESC)
        sw_w, sw_h = dp(50), dp(28)
        v40.draw_switch(d, W - dp(28) - sw_w, ry + dp(14), sw_w, sw_h, on)
    y += card_h + dp(12)

    # ── 카드 2: 집 · 회사 · 경로 ─────────────────────────────────
    y = section_label(y, "집 · 회사 · 경로")
    c2h = dp(212)
    rounded(d, [dp(12), y, W - dp(12), y + c2h], dp(16), fill=(30, 30, 30), outline=(42, 42, 42), width=2)
    b = [dp(28), y + dp(14), W - dp(28), y + dp(56)]
    rounded(d, b, dp(10), fill=(42, 42, 42))
    text(d, ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2), "집 · 회사 저장 편집", 33, (185, 246, 202), anchor="mm")
    text(d, (dp(28), y + dp(66)), "선택한 목적지를 집/회사로 저장", 23, (158, 158, 158))
    half = (W - dp(56) - dp(8)) // 2
    for i, lab in enumerate(["집으로 저장", "회사로 저장"]):
        bx0 = dp(28) + i * (half + dp(8))
        bb = [bx0, y + dp(90), bx0 + half, y + dp(122)]
        rounded(d, bb, dp(10), fill=(42, 42, 42))
        text(d, ((bb[0] + bb[2]) // 2, (bb[1] + bb[3]) // 2), lab, 29, (185, 246, 202), anchor="mm")
    text(d, (dp(28), y + dp(130)), "경로 방식 (추천 도로 ↔ 자주 가는 경로)", 23, (158, 158, 158))
    for i, (lab, on) in enumerate([("추천 도로", True), ("자주 가는 경로", False)]):
        bx0 = dp(28) + i * (half + dp(8))
        bb = [bx0, y + dp(156), bx0 + half, y + dp(196)]
        rounded(d, bb, dp(10), fill=(0, 230, 118) if on else (42, 42, 42),
                outline=None if on else (52, 59, 66), width=2)
        text(d, ((bb[0] + bb[2]) // 2, (bb[1] + bb[3]) // 2), lab, 30, (0, 0, 0) if on else (176, 190, 197), anchor="mm",
             bold=on)
    y += c2h + dp(12)

    # ── 카드 3: 내 제보 · 진단 기록 ──────────────────────────────
    y = section_label(y, "내 제보 · 진단 기록")
    c3h = dp(178)
    rounded(d, [dp(12), y, W - dp(12), y + c3h], dp(16), fill=(30, 30, 30), outline=(42, 42, 42), width=2)
    for i, (lab, col) in enumerate([("내 제보 내역 보기", (185, 246, 202)), ("자체 크래시 기록 보기", (255, 204, 128))]):
        bb = [dp(28), y + dp(14) + i * dp(52), W - dp(28), y + dp(14) + i * dp(52) + dp(42)]
        rounded(d, bb, dp(10), fill=(42, 42, 42))
        text(d, ((bb[0] + bb[2]) // 2, (bb[1] + bb[3]) // 2), lab, 32, col, anchor="mm")
    text(d, (dp(28), y + dp(128)), "최근 오류 기록 없음", 25, DESC)
    y += c3h + dp(14)

    # 안내 상자 — 옮겨진 설정
    box = [dp(12), y, W - dp(12), y + dp(96)]
    rounded(d, box, dp(14), fill=(18, 32, 24), outline=(0, 120, 64), width=2)
    text(d, (dp(26), y + dp(12)), "API 키 · 안경 연결/펌업 · 후원하기는 설정 드롭다운에서", 29, (0, 230, 118))
    text(d, (dp(26), y + dp(46)), "위 탭(API 입력 · 펌업 · 후원)으로 열립니다.", 27, (200, 210, 205))
    text(d, (dp(26), y + dp(74)), "기존 API 키·제보·집/회사 데이터는 그대로 보존됩니다.", 25, (150, 156, 160))
    return img


def verify(main_img, dd_img):
    a = np.asarray(main_img).astype(int)
    # ① 심플 메인: 하단 시트·검색창·이동수단 3개·초록 버튼 존재
    sheet = a[H - dp(560):, :, :]
    assert (sheet.mean(axis=2) < 50).mean() > 0.6, "① 하단 시트가 어둡지 않다"
    green = (a[..., 1] > 150) & (a[..., 0] < 90) & (a[..., 2] < 140)
    assert int(green[H - dp(560):, :].sum()) > 5000, "① 길안내 시작 초록 버튼 없음"
    # ② 드롭다운: 흰색 4줄 팝업 — 220dp 폭 × (50dp*4+12dp) 높이
    b = np.asarray(dd_img).astype(int)
    white = (b[..., 0] > 240) & (b[..., 1] > 240) & (b[..., 2] > 240)
    # 팝업(흰 카드)은 넓은 흰 행들이 이어진 덩어리 — 지도 흰 도로(좁은 줄)와 구별
    row_white = white.sum(axis=1)
    pop_rows = np.where(row_white > dp(150))[0]
    assert len(pop_rows) > 0, "② 흰 팝업 카드가 없다"
    y0, y1 = pop_rows.min(), pop_rows.max() + 1
    col_white = white[y0:y1, :].sum(axis=0)
    pop_cols = np.where(col_white > (y1 - y0) * 0.5)[0]
    x0, x1 = pop_cols.min(), pop_cols.max() + 1
    pw, ph = x1 - x0, y1 - y0
    assert abs(pw - dp(220)) < 8, f"② 팝업 폭 {pw} != {dp(220)}"
    assert abs(ph - (dp(50) * 4 + dp(12))) < 10, f"② 팝업 높이 {ph}"
    # 팝업이 ⚙️ 버튼 아래 오른쪽 정렬
    assert x0 > W * 0.35 and abs(x1 - (W - 46)) < 4, f"② 팝업이 ⚙️ 버튼 아래 오른쪽 끝에 맞춰 있지 않다 ({x0}..{x1})"
    # 팝업 안 줄 간격 — 어두운 글자 줄 4개
    inside = b[y0:y1, x0:x1, :]
    dark_rows = (inside.mean(axis=2) < 120).sum(axis=1)
    bands = int((np.diff((dark_rows > 12).astype(int)) == 1).sum())
    assert bands >= 4, f"② 팝업 글자 줄 {bands} 개 (4줄이어야)"
    return pw, ph


def verify_settings(img):
    a = np.asarray(img).astype(int)
    green = (a[..., 1] > 150) & (a[..., 0] < 90) & (a[..., 2] < 140)
    # 선택된 탭 · 추천 도로 버튼
    assert int(green[dp(100):dp(180), :].sum()) > 3000, "③ 선택 탭(세부 설정) 초록색 없음"
    # 스위치 6개(초록 thumb 3개 + 회색 3개)
    assert int(green[dp(200):, :].sum()) > 8000, "③ 토글 스위치 초록 없음"
    # 카드 3개(회색 30,30,30) 존재
    card = (np.abs(a[..., 0] - 30) < 4) & (np.abs(a[..., 1] - 30) < 4) & (np.abs(a[..., 2] - 30) < 4)
    assert card.mean() > 0.25, f"③ 설정 카드 비중 {card.mean():.2f}"
    return int(green.sum())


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
    out1 = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/out_preview_phone_v4_4_main.png"
    out2 = sys.argv[2] if len(sys.argv) > 2 else "/workspace/work/rokid-maps/out_preview_phone_v4_4_settings.png"
    m = render_main(False)
    dd = render_main(True)
    st = render_settings()
    pw, ph = verify(m, dd)
    gset = verify_settings(st)
    save_sheet([
        (m, "① v4.4 심플 메인 — 전면 지도 · 검색창 · 집/회사 · 차량/대중교통/도보 · 길안내 시작/가상 테스트/저장"),
        (dd, "② v4.4 설정 드롭다운 — 카카오톡 스타일 둥근 흰색 4줄 (세부 설정 · API 입력 · 펌업 (업데이트) · 후원하기)"),
    ], out1)
    save_sheet([
        (st, "③ v4.4 설정 · 세부 설정 — 탭 4개 + 안경 설정 · 집/회사·경로 · 내 제보·진단 기록(자체 크래시)"),
    ], out2)
    print(f"pixel check OK — dropdown {pw}x{ph}px (220dp·4줄), settings green px {gset}")


if __name__ == "__main__":
    main()
