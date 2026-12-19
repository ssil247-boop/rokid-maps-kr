#!/usr/bin/env python3
"""
v5.5 폰 앱 예상화면 — **순정 내비 원스톱 자동 연동 · 오디오 완전 양보 · 기본 순정 앱 선택 ·
앱 시작 시 안경 자동 연결(#15629) · 안경 Wake-on-Connect(#15640)**.

  preview_phone_v5_5_autolaunch.png (1920x1080)
    ① 세부 설정 — 기본 연동 순정 앱 선택 칩(네이버지도 기본·티맵·카카오내비) + `앱 시작 시 안경 자동 연결 ON/OFF` 스위치(기본 ON)
    ② 메인(연동 ON) — `🧭 순정 내비 바로 열기 · 네이버지도` 버튼 · `🧭 네이버지도로 길안내` 버튼 · ROKID 연결됨
    ③ `길안내 시작` 원스톱 3단계 — ROKID 자동 시작 → 오디오 완전 양보 → 공식 딥링크 실행 + 안경 Wake-on-Connect

사용: python3 tools/phone_preview_v255.py [출력파일]
"""
import os
import sys

from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import phone_preview_v238 as v38  # noqa: E402

SW, SH = 1920, 1080
BG = (14, 15, 16)
PANEL = (21, 23, 25)
BORDER = (52, 57, 60)
CARD = (24, 26, 28)
CARD_EDGE = (56, 60, 62)
TXT = (226, 228, 230)
DESC = (130, 136, 140)
ACCENT = (0, 230, 118)
ORANGE = (255, 183, 77)
BLUE = (79, 195, 247)
DIVIDER = (44, 46, 48)
THUMB = (0, 230, 118)
TRACK_ON = (0, 150, 90)
TRACK_OFF = (66, 66, 66)


def font(size):
    return v38.font(size)


def text(d, xy, s, size, fill, anchor="la", bold=False):
    d.text(xy, s, font=font(size), fill=fill, anchor=anchor,
           stroke_width=1 if bold else 0, stroke_fill=fill)


def wrap(d, s, size, max_w):
    lines = []
    for para in s.split("\n"):
        if not para.strip():
            lines.append("")
            continue
        words = para.split(" ")
        cur = ""
        for wd in words:
            trial = (cur + " " + wd).strip()
            if d.textlength(trial, font=font(size)) > max_w and cur:
                lines.append(cur)
                cur = wd
            else:
                cur = trial
        if cur:
            lines.append(cur)
    return lines


def rrect(d, box, r, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def toggle(d, x, y, on, w=50, h=28):
    track = TRACK_ON if on else TRACK_OFF
    rrect(d, [x, y, x + w, y + h], h // 2, fill=track)
    r = h // 2 - 3
    cx = x + w - h // 2 if on else x + h // 2
    d.ellipse([cx - r, y + h // 2 - r, cx + r, y + h // 2 + r], fill=THUMB if on else (120, 120, 120))


def radio(d, cx, cy, on, r=8):
    d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=ACCENT, width=2)
    if on:
        d.ellipse([cx - r + 4, cy - r + 4, cx + r - 4, cy + r - 4], fill=ACCENT)


def draw_panel1(d, px, py, pw, ph):
    """① 세부 설정 — 순정 앱 선택 칩 + 앱 시작 시 안경 자동 연결 스위치."""
    rrect(d, [px, py, px + pw, py + ph], 24, fill=PANEL, outline=BORDER, width=2)
    sx, sy, sw = px + 18, py + 16, pw - 36
    # 헤더
    rrect(d, [sx, sy, sx + sw, sy + 48], 12, fill=(28, 30, 32))
    text(d, (sx + 14, sy + 24), "세부 설정", 16, TXT, anchor="lm", bold=True)
    text(d, (sx + sw - 14, sy + 24), "Balni 내비 v5.5", 11.5, DESC, anchor="rm")

    # ── 순정 내비 알림 연동 카드 ──
    c0 = sy + 58
    card_h = 470
    rrect(d, [sx, c0, sx + sw, c0 + card_h], 14, fill=CARD, outline=CARD_EDGE, width=1)
    text(d, (sx + 16, c0 + 22), "순정 내비 알림 연동", 14.5, ACCENT, anchor="lm", bold=True)

    y = c0 + 46
    text(d, (sx + 16, y), "순정 내비 알림 연동 ON/OFF", 14.5, TXT, anchor="la", bold=True)
    toggle(d, sx + sw - 16 - 50, y - 4, True)
    desc = ("켜면 네이버지도·티맵·카카오내비·카카오맵 진행 중 알림을 안경 하단 3분할 HUD로 미러링. "
            "길안내 시작 시 ROKID 자동 시작 → 오디오 양보 → 순정 앱 자동 전달")
    for i, ln in enumerate(wrap(d, desc, 11, sw - 32)[:2]):
        text(d, (sx + 16, y + 22 + i * 16), ln, 11, DESC, anchor="la")

    y2 = y + 66
    text(d, (sx + 16, y2 + 14), "알림 접근 권한: 허용됨 · 연동 ON", 11.5, (102, 187, 106), anchor="lm", bold=True)
    bw = 86
    rrect(d, [sx + sw - 16 - bw, y2, sx + sw - 16, y2 + 28], 8, fill=(42, 46, 44), outline=(70, 74, 76), width=1)
    text(d, (sx + sw - 16 - bw / 2, y2 + 14), "허용됨", 11, (110, 140, 120), anchor="mm", bold=True)
    text(d, (sx + 16, y2 + 40), "지원 앱: 네이버지도 · 티맵 · 카카오내비 · 카카오맵 (알림만 읽음 — 접근성·크롤링 없음)",
         10.5, DESC, anchor="la")

    # v5.5: 기본 연동 순정 앱 선택 칩
    y3 = y2 + 64
    text(d, (sx + 16, y3), "기본 연동 순정 앱 (원스톱 실행)", 14.5, TXT, anchor="la", bold=True)
    chip_desc = ("길안내 시작 을 누를 때 목적지·이동수단을 자동으로 넘길 앱 — 공식 딥링크 nmap:// · tmap:// · "
                 "kakaonavi://→kakaomap:// (기본 네이버지도)")
    for i, ln in enumerate(wrap(d, chip_desc, 11, sw - 32)[:2]):
        text(d, (sx + 16, y3 + 21 + i * 16), ln, 11, DESC, anchor="la")

    chip_y = y3 + 62
    chip_w = (sw - 32 - 16) // 3
    chips = [("네이버지도", True), ("티맵", False), ("카카오내비", False)]
    for i, (label, on) in enumerate(chips):
        cx0 = sx + 16 + i * (chip_w + 8)
        rrect(d, [cx0, chip_y, cx0 + chip_w, chip_y + 38], 19,
              fill=(10, 38, 24) if on else (32, 34, 36),
              outline=ACCENT if on else (74, 78, 80), width=2 if on else 1)
        radio(d, cx0 + 20, chip_y + 19, on)
        text(d, (cx0 + 34, chip_y + 19), label, 12.5, ACCENT if on else (200, 204, 206), anchor="lm", bold=on)

    text(d, (sx + 16, chip_y + 48), "선택 저장: EncryptedSharedPreferences · 기본 네이버지도", 10.5, DESC, anchor="la")

    # 구분선 + 보조 차선 힌트
    d.line([(sx + 16, c0 + 352), (sx + sw - 16, c0 + 352)], fill=DIVIDER, width=1)
    y4 = c0 + 370
    text(d, (sx + 16, y4), "보조 차선 힌트 ON/OFF", 14.5, TXT, anchor="la", bold=True)
    toggle(d, sx + sw - 16 - 50, y4 - 4, True)
    hint = "회전 300m 이내에만 초단순 4칸 보조 차선 표출 · 직진 중 가운데 60% 비움 (기본 ON)"
    for i, ln in enumerate(wrap(d, hint, 11, sw - 32)[:2]):
        text(d, (sx + 16, y4 + 22 + i * 16), ln, 11, DESC, anchor="la")

    # ── 안경 설정 카드 (v5.5 #15629: 앱 시작 시 안경 자동 연결 ON/OFF) ──
    g0 = c0 + card_h + 14
    g_h = ph - (g0 - py) - 16
    rrect(d, [sx, g0, sx + sw, g0 + g_h], 14, fill=CARD, outline=CARD_EDGE, width=1)
    text(d, (sx + 16, g0 + 22), "안경 설정", 14.5, ACCENT, anchor="lm", bold=True)
    ty = g0 + 42
    text(d, (sx + 16, ty), "앱 시작 시 안경 자동 연결 ON/OFF", 14.5, TXT, anchor="la", bold=True)
    toggle(d, sx + sw - 16 - 50, ty - 4, True)
    auto_desc = ("앱을 열면 ROKID 연결(안경 스트리밍 시작 + 안경 HUD 깨우기)을 자동으로 시도합니다. "
                 "세션당 1회만 시도 · 블루투스 OFF·권한 미허용·페어링 안경 없음이면 조용히 넘어가거나 1회 안내 (기본 ON)")
    for i, ln in enumerate(wrap(d, auto_desc, 11, sw - 32)[:4]):
        text(d, (sx + 16, ty + 22 + i * 16), ln, 11, DESC, anchor="la")

    # 안경 설정 카드 아래 Wake-on-Connect 요약
    wy = ty + 20 + 4 * 16 + 10
    rrect(d, [sx + 12, wy, sx + sw - 12, g0 + g_h - 12], 10, fill=(16, 30, 34), outline=(30, 84, 96), width=1)
    text(d, (sx + 24, wy + 16), "안경 Wake-on-Connect (#15640)", 11.5, BLUE, anchor="lm", bold=True)
    for i, ln in enumerate(wrap(d, "블루투스 연결 성립·StateMessage 수신 시 setShowWhenLocked·setTurnScreenOn + "
                                   "2.5초 이하 PARTIAL_WAKE_LOCK 즉시 해제. 안경 전원 OFF·BT 단절은 깨울 수 없음",
                               10.5, sw - 48)[:2]):
        text(d, (sx + 24, wy + 32 + i * 15), ln, 10.5, (150, 190, 200), anchor="la")

    text(d, (px + pw // 2, py + ph + 24), "① 세부 설정 — 기본 순정 앱 칩 + 앱 시작 시 안경 자동 연결 ON",
         17, (225, 250, 235), anchor="mm", bold=True)


def draw_panel2(d, px, py, pw, ph):
    """② 메인(연동 ON) — 순정 내비 바로 열기 · 길안내 시작 라벨 · ROKID 연결됨."""
    rrect(d, [px, py, px + pw, py + ph], 24, fill=PANEL, outline=BORDER, width=2)
    sx, sy, sw = px + 16, py + 16, pw - 32

    # 지도 배경 흉내 (어두운 도로 격자)
    rrect(d, [sx, sy, sx + sw, sy + 300], 14, fill=(18, 24, 22), outline=(40, 60, 50), width=1)
    for i in range(1, 6):
        d.line([(sx + 20, sy + i * 50), (sx + sw - 20, sy + i * 50)], fill=(26, 40, 34), width=1)
    for i in range(1, 5):
        d.line([(sx + i * 110, sy + 20), (sx + i * 110, sy + 280)], fill=(26, 40, 34), width=1)

    # 헤더
    rrect(d, [sx, sy, sx + sw, sy + 46], 12, fill=(20, 22, 24))
    text(d, (sx + 12, sy + 14), "Balni 내비", 16, TXT, anchor="lm", bold=True)
    text(d, (sx + 12, sy + 32), "지도 · 길안내", 10.5, ACCENT, anchor="lm")
    rrect(d, [sx + sw - 254, sy + 7, sx + sw - 140, sy + 39], 8, fill=(0, 150, 90))
    text(d, (sx + sw - 197, sy + 23), "ROKID 연결됨", 10.5, (8, 20, 14), anchor="mm", bold=True)
    text(d, (sx + sw - 96, sy + 23), "배터리 84%", 9.5, (185, 246, 202), anchor="mm", bold=True)
    rrect(d, [sx + sw - 58, sy + 5, sx + sw - 14, sy + 41], 10, fill=(34, 38, 40))
    text(d, (sx + sw - 36, sy + 23), "설정", 14, TXT, anchor="mm")

    # 지도 위 경로선
    d.line([(sx + 120, sy + 250), (sx + 220, sy + 170), (sx + 330, sy + 120), (sx + 430, sy + 90)],
           fill=(0, 200, 110), width=6, joint="curve")
    d.ellipse([sx + 108, sy + 238, sx + 132, sy + 262], fill=(79, 195, 247))
    d.ellipse([sx + 420, sy + 80, sx + 440, sy + 100], fill=ACCENT)

    # 하단 시트
    sh_y = sy + 312
    rrect(d, [sx, sh_y, sx + sw, sy + ph - 16], 16, fill=(24, 26, 28), outline=(50, 54, 56), width=1)
    # 검색창
    inner_x, inner_w = sx + 14, sw - 28
    rrect(d, [inner_x, sh_y + 12, inner_x + inner_w, sh_y + 48], 12, fill=(34, 36, 38))
    text(d, (inner_x + 14, sh_y + 30), "인천광역시청", 14, TXT, anchor="lm")
    text(d, (inner_x + inner_w - 20, sh_y + 30), "검색", 13, ACCENT, anchor="mm")

    # 집/회사 카드
    rrect(d, [inner_x, sh_y + 56, inner_x + inner_w // 2 - 4, sh_y + 100], 10, fill=(30, 32, 34))
    text(d, (inner_x + 12, sh_y + 70), "우리집", 12.5, TXT, anchor="lm", bold=True)
    text(d, (inner_x + 12, sh_y + 88), "탭해서 저장", 10, DESC, anchor="lm")
    rrect(d, [inner_x + inner_w // 2 + 4, sh_y + 56, inner_x + inner_w, sh_y + 100], 10, fill=(30, 32, 34))
    text(d, (inner_x + inner_w // 2 + 16, sh_y + 70), "회사", 12.5, TXT, anchor="lm", bold=True)
    text(d, (inner_x + inner_w // 2 + 16, sh_y + 88), "탭해서 저장", 10, DESC, anchor="lm")

    # 이동수단 칩
    my = sh_y + 108
    cw = (inner_w - 18) // 4
    for i, (lbl, on) in enumerate([("차량", True), ("도보", False), ("대중교통", False), ("자전거", False)]):
        cx0 = inner_x + i * (cw + 6)
        rrect(d, [cx0, my, cx0 + cw, my + 30], 8, fill=(10, 38, 24) if on else (32, 34, 36),
              outline=ACCENT if on else (66, 70, 72), width=1)
        text(d, (cx0 + cw / 2, my + 15), lbl, 11, ACCENT if on else (200, 204, 206), anchor="mm", bold=on)

    # v5.5: 순정 내비 바로 열기 버튼 (연동 ON 일 때만)
    by = my + 38
    rrect(d, [inner_x, by, inner_x + inner_w, by + 38], 9, fill=(19, 38, 27), outline=ACCENT, width=2)
    text(d, (inner_x + inner_w / 2, by + 19), "순정 내비 바로 열기 · 네이버지도", 13, (105, 240, 174), anchor="mm", bold=True)

    # 경로 카드
    ry = by + 46
    rrect(d, [inner_x, ry, inner_x + inner_w, ry + 76], 10, fill=(18, 34, 24), outline=(34, 90, 60), width=1)
    text(d, (inner_x + 12, ry + 18), "인천광역시청", 13.5, TXT, anchor="lm", bold=True)
    text(d, (inner_x + 12, ry + 42), "네이버지도로 '인천광역시청' 길안내를 전달했습니다", 11.5, (129, 199, 132), anchor="lm", bold=True)
    text(d, (inner_x + 12, ry + 60), "이동 수단: 차량 · 순정 내비 연동 ON", 10.5, (120, 160, 140), anchor="lm")

    # 하단 버튼 3개: 길안내 시작(=네이버지도로 길안내) · 모의주행 · 저장
    ny = ry + 84
    bw1 = int(inner_w * 0.46)
    bw2 = int(inner_w * 0.32)
    bw3 = inner_w - bw1 - bw2 - 12
    rrect(d, [inner_x, ny, inner_x + bw1, ny + 46], 10, fill=(0, 230, 118))
    text(d, (inner_x + bw1 / 2, ny + 23), "네이버지도로 길안내", 12.5, (0, 0, 0), anchor="mm", bold=True)
    rrect(d, [inner_x + bw1 + 6, ny, inner_x + bw1 + 6 + bw2, ny + 46], 10, fill=(27, 58, 27), outline=(50, 100, 60), width=1)
    text(d, (inner_x + bw1 + 6 + bw2 / 2, ny + 23), "모의주행", 12, (105, 240, 174), anchor="mm", bold=True)
    rrect(d, [inner_x + bw1 + bw2 + 12, ny, inner_x + inner_w, ny + 46], 10, fill=(42, 42, 44))
    text(d, (inner_x + bw1 + bw2 + 12 + bw3 / 2, ny + 23), "저장", 12, (255, 214, 0), anchor="mm", bold=True)

    text(d, (px + pw // 2, py + ph + 24), "② 메인(연동 ON) — 순정 내비 바로 열기 + 길안내 시작 라벨",
         17, (225, 250, 235), anchor="mm", bold=True)


def draw_panel3(d, px, py, pw, ph):
    """③ 길안내 시작 원스톱 3단계 + 공식 딥링크."""
    rrect(d, [px, py, px + pw, py + ph], 24, fill=PANEL, outline=BORDER, width=2)
    sx, sy, sw = px + 18, py + 16, pw - 36
    rrect(d, [sx, sy, sx + sw, sy + 46], 12, fill=(20, 22, 24))
    text(d, (sx + 14, sy + 23), "길안내 시작 (연동 ON) — 원스톱 3단계", 14.5, TXT, anchor="lm", bold=True)

    steps = [
        ("①", "ROKID 연결 자동 시작", "스트리밍이 꺼져 있으면 자동 시작(권한 없으면 요청 안내, 실패 시 토스트)", ACCENT),
        ("②", "오디오 완전 양보", "MODE_NORMAL + abandonAudioFocus · SCO/TTS/차임 해제 → MODE_IN_COMMUNICATION 0건", ORANGE),
        ("③", "공식 딥링크로 순정 내비 실행", "기본 순정 앱(네이버지도·티맵·카카오내비)에 목적지·이동수단 전달", BLUE),
    ]
    y = sy + 62
    for num, title, desc, col in steps:
        box_h = 78
        rrect(d, [sx, y, sx + sw, y + box_h], 12, fill=CARD, outline=col, width=2)
        text(d, (sx + 16, y + 24), f"{num} {title}", 15, col, anchor="lm", bold=True)
        for i, ln in enumerate(wrap(d, desc, 11, sw - 32)[:2]):
            text(d, (sx + 16, y + 44 + i * 16), ln, 11, (190, 196, 200), anchor="la")
        # 화살표
        if num != "③":
            text(d, (sx + sw / 2, y + box_h + 9), "▼", 12, (120, 150, 130), anchor="mm")
        y += box_h + 16

    # 딥링크 예시 박스
    dl_h = 224
    rrect(d, [sx, y, sx + sw, y + dl_h], 12, fill=(10, 16, 14), outline=(30, 70, 52), width=1)
    text(d, (sx + 14, y + 18), "공식 딥링크 (기본 앱별 · 이동수단 4종)", 12.5, ACCENT, anchor="lm", bold=True)
    urls = [
        ("네이버지도", [
            "nmap://route/car?dlat=37.4563000&dlng=126.7052000",
            "  &dname=%EC%9D%B8%EC%B2%9C%EA%B4%91%EC%97%AD%EC%8B%9C%EC%B2%AD",
            "  &appname=com.rokid.hud.phone   (car/public/walk/bicycle)",
        ]),
        ("티맵", ["tmap://route?goalname=%EC%9D%B8%EC%B2%9C…&goalx=126.7052000&goaly=37.4563000"]),
        ("카카오내비", ["kakaonavi://navigate?name=…&x=126.7052000&y=37.4563000",
                       "  → 실패 시 kakaomap://route?ep=37.4563000,126.7052000&by=car"]),
    ]
    uy = y + 40
    for app, lines in urls:
        text(d, (sx + 14, uy), f"· {app}", 11.5, (160, 210, 180), anchor="la", bold=True)
        uy += 17
        for ln in lines:
            text(d, (sx + 22, uy), ln, 10.2, (150, 200, 175), anchor="la")
            uy += 15
        uy += 6

    # 안경 Wake-on-Connect 박스
    wy = y + dl_h + 14
    wh = ph - (wy - py) - 16
    rrect(d, [sx, wy, sx + sw, wy + wh], 12, fill=(14, 28, 34), outline=(36, 96, 110), width=1)
    text(d, (sx + 14, wy + 20), "안경 (glasses) Wake-on-Connect · v5.5", 13, BLUE, anchor="lm", bold=True)
    wlines = [
        "· setShowWhenLocked(true) · setTurnScreenOn(true) + 구형 폴백 플래그",
        "· PARTIAL_WAKE_LOCK 2.5초 이하 + try-catch + finally 즉시 해제",
        "· 폰 ROKID 연결/StateMessage 수신 → HudWakeService 가 HUD 를 앞으로",
        "· 정직한 제약: 안경 전원 OFF·BT 단절은 깨울 수 없음",
        "· 배터리 최적화 제외 · 다른 앱 위에 표시 권장",
    ]
    for i, ln in enumerate(wlines):
        text(d, (sx + 16, wy + 40 + i * 19), ln, 11, (165, 205, 215), anchor="la")

    text(d, (px + pw // 2, py + ph + 24), "③ 원스톱 3단계 + 공식 딥링크 · 안경 Wake-on-Connect",
         17, (225, 250, 235), anchor="mm", bold=True)


SHEET = Image.new("RGB", (SW, SH), BG)


def main():
    global SHEET
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_5/preview_phone_v5_5_autolaunch.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    SHEET = Image.new("RGB", (SW, SH), BG)
    d = ImageDraw.Draw(SHEET)

    text(d, (40, 30), "Balni 내비 v5.5", 38, ACCENT, anchor="la", bold=True)
    text(d, (386, 40), "순정 내비 원스톱 자동 연동 · 오디오 완전 양보 · 앱 시작 시 안경 자동 연결",
         22, (210, 240, 222), anchor="la", bold=True)
    text(d, (40, 86), "길안내 시작 → ROKID 자동 시작 → 오디오 완전 양보(MODE_NORMAL) → 공식 딥링크로 순정 내비 실행 · "
                      "기본 순정 앱 선택(네이버지도 기본 · 티맵 · 카카오내비) · 앱 시작 시 안경 자동 연결(기본 ON) · 안경 Wake-on-Connect",
         14.5, (120, 150, 134), anchor="la")

    pw, ph = 560, 800
    gap = (SW - 3 * pw - 80) // 2
    positions = [40 + i * (pw + gap) for i in range(3)]
    draw_panel1(d, positions[0], 126, pw, ph - 24)
    draw_panel2(d, positions[1], 126, pw, ph - 24)
    draw_panel3(d, positions[2], 126, pw, ph - 24)

    banner = ("v5.5 (versionCode 53) · 공식 URL Scheme 만 사용(nmap:// · tmap:// · kakaonavi://→kakaomap://) · "
              "접근성 서비스·화면 크롤링 0 · 키 하드코딩 0 · Wake-on-Connect 는 전원 OFF·BT 단절 시 불가")
    rrect(d, [40, SH - 70, SW - 40, SH - 22], 14, fill=(10, 20, 15), outline=(30, 60, 44), width=1)
    text(d, (SW // 2, SH - 46), banner, 14.5, (150, 200, 175), anchor="mm", bold=True)

    SHEET.save(out)

    # 픽셀 검증 — 그린 요소(칩·스위치·버튼) 존재 + 자동 연결 스위치 위치 확인
    import numpy as np
    a = np.asarray(SHEET).astype(int)

    def green(box):
        x0, y0, x1, y1 = box
        sub = a[y0:y1, x0:x1, :]
        return int(((sub[..., 1] >= 150) & (sub[..., 0] <= 90) & (sub[..., 2] <= 150)).sum())

    for i, px in enumerate(positions):
        assert green((px, 126, px + pw, 902)) > 2000, f"패널 {i} 그린 요소 부족"
    # 패널 3 의 블루 박스(안경 Wake-on-Connect) 존재
    px3 = positions[2]
    sub = a[600:900, px3:px3 + pw, :]
    blue = int(((sub[..., 2] >= 100) & (sub[..., 0] <= 90) & (sub[..., 1] >= 120)).sum())
    assert blue > 500, "패널 3 Wake-on-Connect 박스 없음"
    print(f"saved {out} ({SW}x{SH})")


if __name__ == "__main__":
    main()
