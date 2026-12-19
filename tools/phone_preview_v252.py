#!/usr/bin/env python3
"""
v5.2 폰 앱 예상화면 — **ROKID 연결 문구 · 헤더 배터리 · 제보 버튼 상단 고정 · 모의주행 중지 · 북쪽 고정 지도 · API 키 보기/복사 · 익명 제보 설정**.

  preview_phone_v5_2_main.png (4 패널)
    ① 메인 — 헤더 `ROKID 연결됨` 칩 + `배터리 84%` · `길안내 시작`/`모의주행` 높이 48dp 통일
    ② 내비(모의주행 중) — 상단 바 첫 줄에 `음성 제보 · 카메라 제보 · 속도 제보`(44dp) ·
       안내 줄에 `■ 모의주행 중지`(주황) · 지도는 북쪽 고정 + 차량 화살표만 진행 방위로 회전 ·
       인천 경찰청 TOD 추정 배지 `[⏱ 18s·추정] 3현시 (인천 경찰청 TOD 계획표 추정)`
    ③ 내비(실시간 신호) — 서울 T Data 실시간 배지 `[▲ 진행 12s] 직진 (서울 T Data 실시간)`
    ④ API 입력 — 모든 키 칸이 처음엔 가림(····) · `보기`/`복사` 버튼 · 한 칸은 펼쳐 보임 · `복사됐어요` 토스트 ·
       아래쪽에 `익명 도로 제보 공유 ON/OFF` 스위치 + 중계 URL(공란) + 동의 문구

  preview_phone_v5_2_api.png — ④ API 입력 화면 크게 1장

사용: python3 tools/phone_preview_v252.py <preview_phone_v5_2_main.png> <preview_phone_v5_2_api.png>
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import phone_preview_v238 as v38  # noqa: E402
import phone_preview_v240 as v40  # noqa: E402
import phone_preview_v245 as v245  # noqa: E402
import phone_preview_v246 as v46  # noqa: E402

W, H = v38.W, v38.H
GAP, CAP = v38.GAP, v38.CAP
BG = (18, 18, 18)
ACCENT = (0, 230, 118)
S = W / 390.0


def dp(v):
    return int(round(v * S))


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v40.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def rounded(d, box, r, fill=None, outline=None, width=2):
    d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def arrow_marker(d, x, y, angle_deg):
    """차량 화살표 마커 — 진행 방위(angle_deg, 0=북, 시계방향)로 회전한 흰 화살표."""
    import math
    d.ellipse([x - 48, y - 48, x + 48, y + 48], fill=(255, 255, 255))
    d.ellipse([x - 40, y - 40, x + 40, y + 40], fill=(21, 101, 192))
    base = [(0, -32), (20, 22), (0, 10), (-20, 22)]
    rad = math.radians(angle_deg)
    pts = []
    for px, py in base:
        rx = px * math.cos(rad) - py * math.sin(rad)
        ry = px * math.sin(rad) + py * math.cos(rad)
        pts.append((x + rx, y + ry))
    d.polygon(pts, fill=(255, 255, 255))


def base_nav_map(arrow_heading_deg=52):
    """북쪽 고정 지도 + 경로 + 회전한 차량 화살표."""
    img = Image.new("RGB", (W, H), v38.BG_MAP)
    d = ImageDraw.Draw(img)
    v38.draw_map(d)
    route = [(540, 1574), (540, 1330), (540, 900), (760, 900), (760, 600), (760, 430), (1010, 430)]
    v46.draw_route(d, route)
    dx, dy = 1010, 430
    d.ellipse([dx - 34, dy - 70, dx + 34, dy - 2], fill=(198, 40, 40))
    d.polygon([(dx - 16, dy - 18), (dx + 16, dy - 18), (dx, dy + 10)], fill=(198, 40, 40))
    d.ellipse([dx - 10, dy - 46, dx + 10, dy - 26], fill=(255, 255, 255))
    arrow_marker(d, 540, 1574, arrow_heading_deg)
    # 나침반 N 표시(북쪽 고정)
    nx, ny = W - 78, 240
    d.ellipse([nx - 34, ny - 34, nx + 34, ny + 34], fill=(16, 20, 24), outline=(52, 59, 66), width=3)
    d.polygon([(nx, ny - 22), (nx + 10, ny + 4), (nx, ny - 2), (nx - 10, ny + 4)], fill=(255, 80, 80))
    text(d, (nx, ny + 16), "N", 24, (255, 255, 255), anchor="mm", bold=True)
    return img


REPORT_BUTTONS = [("음성 제보", (27, 94, 32), (185, 246, 202)),
                  ("카메라 제보", (55, 71, 79), (255, 204, 128)),
                  ("속도 제보", (51, 105, 30), (204, 255, 144))]


def draw_top_bar_v52(img, instruction, distance_text, banner, demo=False):
    """v5.2 상단 바 — 첫 줄에 제보 버튼(44dp) · 안내 줄 · 거리 · 배너."""
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    x0, x1 = 24, W - 24
    pad = dp(14)
    top = 26
    row_h = dp(44)
    # 전체 높이 계산 (배경을 먼저 깔기 위해)
    bar_bottom = top + row_h + dp(6) + dp(34) + dp(4) + dp(26) + (dp(34) if banner else 0) + dp(12)
    d.rounded_rectangle([x0, top, x1, bar_bottom], radius=dp(18), fill=(16, 20, 24, 232),
                        outline=(51, 65, 58, 255), width=2)
    y = top + dp(8)
    # 리포트 줄 (맨 위)
    bx = x1 - pad
    for lab, bgc, fgc in REPORT_BUTTONS:
        tw = d.textlength(lab, font=v40.font(int(30)))
        bw = int(tw) + dp(22)
        bx -= bw
        rounded(d, [bx, y, bx + bw, y + row_h], dp(10), fill=bgc + (255,), outline=(70, 82, 74, 255), width=2)
        text(d, (bx + bw // 2, y + row_h // 2), lab, 30, fgc + (255,), anchor="mm", bold=True)
        bx -= dp(6)
    y += row_h + dp(6)

    # 안내 줄 + (모의주행 중지 / 종료)
    btn_w = dp(112 if demo else 58)
    bx0 = x1 - pad - btn_w
    if demo:
        rounded(d, [bx0, y, bx0 + btn_w, y + dp(34)], dp(8), fill=(255, 109, 0, 255))
        text(d, (bx0 + btn_w // 2, y + dp(17)), "■ 모의주행 중지", 25, (0, 0, 0, 255), anchor="mm", bold=True)
    else:
        rounded(d, [bx0, y, bx0 + btn_w, y + dp(34)], dp(8), fill=(198, 40, 40, 255))
        text(d, (bx0 + btn_w // 2, y + dp(17)), "종료", 28, (255, 255, 255, 255), anchor="mm", bold=True)
    text(d, (x0 + pad, y + dp(16)), instruction, 40, (255, 255, 255, 255), anchor="lm", bold=True)
    y += dp(34) + dp(4)
    text(d, (x0 + pad, y), distance_text, 34, (165, 214, 167, 255), anchor="la", bold=True)
    y += dp(26)

    # 배너 (신호)
    if banner:
        bh = dp(34)
        rounded(d, [x0 + pad - 4, y, x1 - pad + 4, y + bh], dp(8), fill=(26, 38, 48, 255))
        text(d, (x0 + pad, y + bh // 2), banner, 26, (255, 213, 79, 255), anchor="lm", bold=True)
        y += bh

    out = Image.alpha_composite(img.convert("RGBA"), ov).convert("RGB")
    return out, (x0, top, x1, bar_bottom)


def render_nav_v52(instruction, distance_text, banner, demo=False):
    img = base_nav_map(52)
    return draw_top_bar_v52(img, instruction, distance_text, banner, demo=demo)


def render_main_v52():
    """메인 — 헤더 `ROKID 연결됨` + `배터리 84%` · 48dp 통일 버튼."""
    img = v245.render_main(stream_on=True, with_destination=True).convert("RGB")
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)

    # 헤더 오른쪽 다시 그리기 (칩 + 배터리 + ⚙️)
    gb = [W - 46 - dp(46), 44, W - 46, 44 + dp(46)]
    d.rectangle([gb[0] - dp(170), 26, W - 24, 26 + dp(84)], fill=(16, 20, 24, 205))
    rounded(d, gb, dp(12), fill=(31, 36, 41, 240), outline=(52, 59, 66, 255), width=2)
    import phone_preview_v244 as v244
    v244.draw_gear(d, (gb[0] + gb[2]) // 2, (gb[1] + gb[3]) // 2, dp(15), (255, 255, 255, 255))
    # 배터리 칩 (⚙️ 왼쪽)
    bat_w = dp(62)
    bat_x1 = gb[0] - dp(8)
    bat_x0 = bat_x1 - bat_w
    rounded(d, [bat_x0, 44, bat_x1, 44 + dp(30)], dp(15), fill=(23, 37, 27, 240), outline=(27, 94, 32, 255), width=2)
    text(d, ((bat_x0 + bat_x1) // 2, 44 + dp(15)), "배터리 84%", 24, (185, 246, 202, 255), anchor="mm", bold=True)
    # ROKID 연결됨 칩
    chip_x1 = bat_x0 - dp(6)
    chip_x0 = chip_x1 - dp(104)
    rounded(d, [chip_x0, 44, chip_x1, 44 + dp(40)], dp(20), fill=(0, 230, 118, 255))
    text(d, ((chip_x0 + chip_x1) // 2, 44 + dp(20)), "ROKID 연결됨", 25, (0, 0, 0, 255), anchor="mm", bold=True)

    # 하단 시트 버튼 줄 다시 그리기 (48dp · 14sp · 가운데 정렬 통일)
    sheet_top = H - dp(392)
    y = sheet_top + dp(14)
    y += dp(48) + dp(9)
    y += dp(52) + dp(10)
    y += dp(44)
    y += dp(92) + dp(10)
    d.rectangle([0, y - dp(2), W, y + dp(52)], fill=(18, 22, 26, 250))
    bh = dp(48)
    specs = [("길안내 시작", 0.46, (0, 230, 118, 255), (0, 0, 0, 255)),
             ("모의주행", 0.32, (27, 58, 27, 255), (105, 240, 174, 255)),
             ("저장", 0.22, (42, 42, 42, 255), (255, 214, 0, 255))]
    bx = dp(14)
    boxes = {}
    for lab, wfrac, bgc, fgc in specs:
        bw = int((W - dp(28)) * wfrac) - (dp(6) if wfrac < 0.4 else 0)
        rounded(d, [bx, y, bx + bw, y + bh], dp(12), fill=bgc)
        text(d, (bx + bw // 2, y + bh // 2), lab, 34, fgc, anchor="mm", bold=True)
        boxes[lab] = (bx, y, bx + bw, y + bh)
        bx += bw + dp(6)
    # 상태 줄
    d.rectangle([0, y + bh + dp(2), W, y + bh + dp(30)], fill=(18, 22, 26, 250))
    text(d, (W // 2, y + bh + dp(16)), "ROKID 연결됨 — 목적지를 검색하세요", 27, (0, 230, 118, 255), anchor="mm")
    out = Image.alpha_composite(img.convert("RGBA"), ov).convert("RGB")
    return out, boxes


API_FIELDS = [
    ("TMAP 키", "••••••••••••", False, "Kakao/Naver/TMAP"),
    ("ODsay 키", "••••••••••••", False, ""),
    ("서울 T Data 키", "••••••••••••", False, "실시간 신호"),
    ("서울 신호 itstId", "20386", False, "교차로 5자리(선택)"),
    ("경찰청 신호 키", "••••••••••••", False, "인천 경찰청 TOD"),
    ("공공데이터 키", "a1b2c3d4e5f6", True, "보기 눌러 펼친 상태"),
]


def render_api_panel_v52():
    """API 입력 화면 — 가림(····) + 보기/복사 버튼 + 익명 제보 공유 설정."""
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    TXT = (224, 224, 224)
    DESC = (117, 117, 117)

    back = [dp(10), dp(12), dp(10) + dp(44), dp(12) + dp(44)]
    rounded(d, back, dp(12), fill=(31, 36, 41), outline=(52, 59, 66))
    text(d, ((back[0] + back[2]) // 2, (back[1] + back[3]) // 2), "←", 46, (255, 255, 255), anchor="mm")
    text(d, (dp(10) + dp(44) + dp(10), (back[1] + back[3]) // 2), "설정", 52, (255, 255, 255), anchor="lm", bold=True)

    tabs = [("세부 설정", False), ("API 입력", True), ("펌업", False), ("후원", False)]
    tw = (W - dp(24)) // 4
    ty = back[3] + dp(10)
    th = dp(38)
    for i, (lab, on) in enumerate(tabs):
        bx0 = dp(12) + i * tw + dp(3)
        bx1 = dp(12) + (i + 1) * tw - dp(3)
        rounded(d, [bx0, ty, bx1, ty + th], dp(14), fill=(0, 230, 118) if on else (34, 39, 45),
                outline=None if on else (52, 59, 66))
        text(d, ((bx0 + bx1) // 2, ty + th // 2), lab, 31, (0, 0, 0) if on else TXT, anchor="mm", bold=on)

    y = ty + th + dp(14)
    text(d, (dp(22), y), "경로 · 신호 API 키 (처음엔 가려서 표시 · 보기/복사)", 25, (158, 158, 158))
    y += dp(26)

    btn_w = dp(52)
    revealed_box = None
    for lab, value, revealed, hint in API_FIELDS:
        row_h = dp(42)
        x0, x1 = dp(14), W - dp(14)
        copy_x1 = x1
        copy_x0 = copy_x1 - btn_w
        view_x1 = copy_x0 - dp(4)
        view_x0 = view_x1 - btn_w
        edit_x1 = view_x0 - dp(4)
        rounded(d, [x0, y, edit_x1, y + row_h], dp(10), fill=(42, 42, 42), outline=(60, 60, 60))
        text(d, (x0 + dp(10), y + row_h // 2), lab, 24, DESC, anchor="lm")
        shown = value if revealed else "••••••••"
        text(d, (x0 + dp(10), y + row_h // 2 + dp(14)), shown, 26, (255, 255, 255), anchor="lm", bold=revealed)
        if revealed:
            revealed_box = (x0, y, edit_x1, y + row_h)
        rounded(d, [view_x0, y, view_x1, y + row_h], dp(10), fill=(42, 42, 42))
        text(d, ((view_x0 + view_x1) // 2, y + row_h // 2), "숨기기" if revealed else "보기", 25, (185, 246, 202), anchor="mm", bold=True)
        rounded(d, [copy_x0, y, copy_x1, y + row_h], dp(10), fill=(42, 42, 42))
        text(d, ((copy_x0 + copy_x1) // 2, y + row_h // 2), "복사", 25, (255, 204, 128), anchor="mm", bold=True)
        y += row_h + dp(6)

    # 익명 도로 제보 공유 카드
    y += dp(8)
    card_t = y
    card_h = dp(150)
    rounded(d, [dp(14), y, W - dp(14), y + card_h], dp(16), fill=(26, 30, 28), outline=(42, 42, 42))
    text(d, (dp(28), y + dp(24)), "익명 도로 제보 공유 ON/OFF", 28, TXT, anchor="lm", bold=True)
    # 스위치 OFF
    sw_x, sw_y, sw_w, sw_h = W - dp(14) - dp(14) - dp(48), y + dp(12), dp(48), dp(26)
    rounded(d, [sw_x, sw_y, sw_x + sw_w, sw_y + sw_h], sw_h // 2, fill=(66, 66, 66))
    d.ellipse([sw_x + 3, sw_y + 3, sw_x + sw_h - 3, sw_y + sw_h - 3], fill=(158, 158, 158))
    consent = "속도·카메라·차선 등 도로 제보만 익명으로 전송됩니다. 집·회사 주변(300m)과 이름·계정·기기 ID는 보내지 않습니다."
    text(d, (dp(28), y + dp(52)), consent[:34], 22, DESC, anchor="lm")
    text(d, (dp(28), y + dp(74)), consent[34:68], 22, DESC, anchor="lm")
    text(d, (dp(28), y + dp(96)), consent[68:], 22, DESC, anchor="lm")
    rounded(d, [dp(28), y + dp(112), W - dp(28), y + dp(146)], dp(10), fill=(42, 42, 42), outline=(60, 60, 60))
    text(d, (dp(40), y + dp(129)), "중계 서버 URL (선택 · 기본 공란)", 24, (130, 130, 130), anchor="lm")

    # 복사 토스트
    toast = [W // 2 - dp(70), H - dp(96), W // 2 + dp(70), H - dp(56)]
    rounded(d, toast, dp(20), fill=(50, 50, 50), outline=(90, 90, 90))
    text(d, (W // 2, H - dp(76)), "복사됐어요", 27, (255, 255, 255), anchor="mm", bold=True)

    return img, revealed_box, toast


def sheet(panels, out):
    os.makedirs(os.path.dirname(out), exist_ok=True)
    s = Image.new("RGB", (W * len(panels) + GAP * (len(panels) + 1), H + CAP + GAP * 2), BG)
    d = ImageDraw.Draw(s)
    for i, (p, cap) in enumerate(panels):
        x = GAP + i * (W + GAP)
        s.paste(p, (x, GAP))
        text(d, (x + 6, GAP + H + 18), cap, 24, (190, 196, 200), anchor="la")
    s.save(out)
    print(f"saved {out} ({s.width}x{s.height})")


def main():
    out_main = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_2/preview_phone_v5_2_main.png"
    out_api = sys.argv[2] if len(sys.argv) > 2 else out_main.replace("_main.png", "_api.png")

    p_main, boxes = render_main_v52()
    p_demo, demo_bar = render_nav_v52("직진 — 만수사거리", "180m",
                                       "[⏱ 18s·추정] 3현시 (인천 경찰청 TOD 계획표 추정)", demo=True)
    p_live, live_bar = render_nav_v52("좌회전 — 구월사거리", "120m",
                                       "[▲ 진행 12s] 좌회전 (서울 T Data 실시간) · 참고용 · 실제 신호등 확인 필요", demo=False)
    p_api, revealed_box, toast = render_api_panel_v52()

    # ── 화소 검증 ────────────────────────────────────────────────
    a_main = np.asarray(p_main).astype(int)
    a_demo = np.asarray(p_demo).astype(int)
    a_api = np.asarray(p_api).astype(int)

    # ① 헤더에 ROKID 연결됨(초록 칩) + 배터리 칩
    chip = a_main[44:44 + dp(40), W - 46 - dp(46) - dp(8) - dp(62) - dp(6) - dp(104):W - 46 - dp(46) - dp(8) - dp(62) - dp(6), :]
    assert int((chip[..., 1] >= 200).sum()) > 3000, "① ROKID 연결됨 칩이 그려지지 않았다"
    # ① 길안내 시작/모의주행 버튼 높이 같음(48dp)
    for lab in ("길안내 시작", "모의주행"):
        b = boxes[lab]
        assert b[3] - b[1] == dp(48), f"① {lab} 버튼 높이 불일치 {b[3] - b[1]} != {dp(48)}"
    assert boxes["길안내 시작"][1] == boxes["모의주행"][1], "① 버튼 정렬 불일치"

    # ② 제보 버튼 줄이 상단 바 첫 줄(안내 문구보다 위)
    row = a_demo[demo_bar[1]:demo_bar[1] + dp(44), demo_bar[0]:demo_bar[2], :]
    orange_px = int(((a_demo[..., 0] >= 230) & (a_demo[..., 1] >= 90) & (a_demo[..., 1] <= 130) & (a_demo[..., 2] <= 20)).sum())
    assert orange_px > 2500, f"② 모의주행 중지 버튼(주황) 화소 부족 {orange_px}"
    # 제보 버튼 글자 밝은 색 화소가 첫 줄 영역에 있다
    bright_row = int(((row[..., 1] >= 180) & (row[..., 0] >= 150)).sum())
    assert bright_row > 1500, f"② 제보 버튼 줄 화소 부족 {bright_row}"
    # ③ 실시간 배지(노란 글자)
    amber = int(((a_demo[..., 0] >= 235) & (a_demo[..., 1] >= 195) & (a_demo[..., 2] <= 100)).sum())
    assert amber > 800, f"②③ 신호 배너 글자 화소 부족 {amber}"
    # ③ 나침반 N 원(북쪽 고정)
    nx, ny = W - 78, 240
    assert int((a_demo[ny - 30:ny + 30, nx - 30:nx + 30, 0] >= 200).sum()) > 200, "③ 나침반(북쪽 고정) 표식 없음"

    # ④ API 화면 — 보기/복사 버튼 글자, 복사 토스트, 익명 제보 카드
    assert revealed_box is not None
    text_px = int(((a_api[..., 1] >= 180) & (a_api[..., 2] >= 150)).sum())
    assert text_px > 2000, f"④ 보기/숨기기 버튼 글자 화소 부족 {text_px}"
    tx = toast
    tpx = int((a_api[tx[1]:tx[3], tx[0]:tx[2], :].min(axis=-1) >= 40).sum())
    assert tpx > 3000, "④ 복사 토스트 없음"
    # 동의 문구(작은 회색 글자) — 카드 안에 글자 화소
    consent_px = int((a_api[H - dp(560):H - dp(440), dp(28):W - dp(28), 0] >= 100).sum())
    assert consent_px > 500, f"④ 동의 문구 화소 부족 {consent_px}"

    panels = [
        (p_main, "① v5.2 메인 — `ROKID 연결됨` 칩 · `배터리 84%` · 길안내 시작/모의주행 높이 통일(48dp)"),
        (p_demo, "② v5.2 내비(모의주행 중) — 상단 제보 버튼 줄(44dp) · `■ 모의주행 중지` · 북쪽 고정 지도+회전 화살표 · TOD 추정 배지"),
        (p_live, "③ v5.2 내비 — 서울 T Data 실시간 신호 배지 · 제보 버튼이 안내 문구보다 위(항상 탭 가능)"),
        (p_api, "④ v5.2 API 입력 — 키 가림(····)·보기/숨기기·복사·`복사됐어요` 토스트 · 익명 도로 제보 공유 ON/OFF + 동의 문구"),
    ]
    sheet(panels, out_main)
    # API 패널 단독 저장
    os.makedirs(os.path.dirname(out_api), exist_ok=True)
    p_api.save(out_api)
    print(f"saved {out_api} ({p_api.width}x{p_api.height})")
    print(f"pixel check OK — chip px {int((chip[..., 1] >= 200).sum())}, orange demo-stop px {orange_px}, "
          f"report row px {bright_row}, signal amber {amber}, api text px {text_px}, toast px {tpx}")


if __name__ == "__main__":
    main()
