#!/usr/bin/env python3
"""
v5.6 폰 앱 예상화면 — **세부 설정: 연동 모드 미니맵 ON/OFF · 연동 모드 분기 박스 ON/OFF · 도착 시 자동 종료 ON/OFF**.

  preview_phone_v5_6_settings.png (1920x1080)
    ① 세부 설정 `순정 내비 알림 연동` 카드 — `연동 모드 미니맵 ON/OFF`(기본 ON) · `연동 모드 분기 박스 ON/OFF`(기본 ON)
    ② 세부 설정 `안경 설정` 카드 — `앱 시작 시 안경 자동 연결 ON/OFF` · `도착 시 자동 종료 ON/OFF`(기본 ON)
    ③ 도착 시 자동 종료 5초 유예 카운트다운 배너(폰 다이얼로그 `목적지 도착` · `도착했습니다 — 5초 후 자동 종료 (취소 가능)` [취소])
       + 안경 HUD 배너 + 타사 순정 앱 강제 종료 불가 안내

사용: python3 tools/phone_preview_v256.py [출력파일]
"""
import os
import sys

from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hud_preview_v236 as base  # noqa: E402

SW, SH = 1920, 1080
BG = (14, 15, 16)
PANEL = (21, 23, 25)
BORDER = (52, 57, 60)
CARD = (24, 26, 28)
CARD_EDGE = (56, 60, 62)
TXT = (226, 228, 230)
DESC = (130, 136, 140)
ACCENT = (0, 230, 118)
DIVIDER = (44, 46, 48)
THUMB = (0, 230, 118)
TRACK_ON = (0, 150, 90)
TRACK_OFF = (66, 66, 66)
GREEN = (0, 255, 102)
BLACK = (0, 0, 0)


def font(size, bold=False):
    return base.font(size, bold=bold)


def text(d, xy, s, size, fill, anchor="la", bold=False):
    d.text(xy, s, font=font(size, bold=bold), fill=fill, anchor=anchor)


def wrap(d, s, size, max_w):
    lines = []
    for para in s.split("\n"):
        if not para.strip():
            lines.append("")
            continue
        cur = ""
        for wd in para.split(" "):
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
    rrect(d, [x, y, x + w, y + h], h // 2, fill=TRACK_ON if on else TRACK_OFF)
    r = h // 2 - 3
    cx = x + w - h // 2 if on else x + h // 2
    d.ellipse([cx - r, y + h // 2 - r, cx + r, y + h // 2 + r], fill=THUMB if on else (120, 120, 120))


def toggle_row(d, sx, sw, y, title, desc, on=True, desc_lines=2):
    """ToggleRow 스타일 — 왼쪽 제목+설명, 오른쪽 스위치. 다음 y 를 돌려준다."""
    text(d, (sx + 16, y), title, 14.5, TXT, anchor="la", bold=True)
    toggle(d, sx + sw - 16 - 50, y - 4, on)
    lines = wrap(d, desc, 11, sw - 32)
    for i, ln in enumerate(lines[:desc_lines]):
        text(d, (sx + 16, y + 22 + i * 16), ln, 11, DESC, anchor="la")
    return y + 30 + min(len(lines), desc_lines) * 16


def draw_panel1(d, px, py, pw, ph):
    """① 순정 내비 알림 연동 카드 — 보조 차선 힌트 + v5.6 미니맵 · 분기 박스 스위치."""
    rrect(d, [px, py, px + pw, py + ph], 24, fill=PANEL, outline=BORDER, width=2)
    sx, sy, sw = px + 18, py + 16, pw - 36
    rrect(d, [sx, sy, sx + sw, sy + 48], 12, fill=(28, 30, 32))
    text(d, (sx + 14, sy + 24), "세부 설정", 16, TXT, anchor="lm", bold=True)
    text(d, (sx + sw - 14, sy + 24), "Balni 내비 v5.6", 11.5, DESC, anchor="rm")

    c0 = sy + 58
    card_h = ph - 58 - 14
    rrect(d, [sx, c0, sx + sw, c0 + card_h], 14, fill=CARD, outline=CARD_EDGE, width=1)
    text(d, (sx + 16, c0 + 22), "순정 내비 알림 연동", 14.5, ACCENT, anchor="lm", bold=True)

    y = c0 + 46
    text(d, (sx + 16, y), "순정 내비 알림 연동 ON/OFF", 14.5, TXT, anchor="la", bold=True)
    toggle(d, sx + sw - 16 - 50, y - 4, True)
    for i, ln in enumerate(wrap(d, "켜면 네이버지도·티맵·카카오내비·카카오맵 진행 중 알림을 안경 하단 3분할 HUD로 미러링", 11, sw - 32)[:2]):
        text(d, (sx + 16, y + 22 + i * 16), ln, 11, DESC, anchor="la")

    y = y + 62
    text(d, (sx + 16, y + 12), "알림 접근 권한: 허용됨 · 연동 ON", 11.5, (102, 187, 106), anchor="lm", bold=True)
    text(d, (sx + 16, y + 34), "지원 앱: 네이버지도 · 티맵 · 카카오내비 · 카카오맵", 10.5, DESC, anchor="la")

    # 기본 순정 앱 칩(간략)
    y = y + 62
    text(d, (sx + 16, y), "기본 연동 순정 앱 (원스톱 실행)", 14.5, TXT, anchor="la", bold=True)
    chip_y = y + 24
    chip_w = (sw - 32 - 16) // 3
    for i, (label, on) in enumerate([("네이버지도", True), ("티맵", False), ("카카오내비", False)]):
        cx0 = sx + 16 + i * (chip_w + 8)
        rrect(d, [cx0, chip_y, cx0 + chip_w, chip_y + 34], 17,
              fill=(10, 38, 24) if on else (32, 34, 36),
              outline=ACCENT if on else (74, 78, 80), width=2 if on else 1)
        d.ellipse([cx0 + 14, chip_y + 9, cx0 + 30, chip_y + 25], outline=ACCENT, width=2)
        if on:
            d.ellipse([cx0 + 18, chip_y + 13, cx0 + 26, chip_y + 21], fill=ACCENT)
        text(d, (cx0 + 36, chip_y + 17), label, 12.5, ACCENT if on else (200, 204, 206), anchor="lm", bold=on)

    # ── 보조 차선 힌트 + v5.6 스위치 2개 ──
    y = chip_y + 56
    d.line([(sx + 16, y - 8), (sx + sw - 16, y - 8)], fill=DIVIDER, width=1)
    y = toggle_row(d, sx, sw, y + 6, "보조 차선 힌트 ON/OFF",
                   "회전 300m 이내에만 초단순 4칸 보조 차선을 띄웁니다 (기본 ON)", True)
    d.line([(sx + 16, y + 6), (sx + sw - 16, y + 6)], fill=DIVIDER, width=1)
    y = toggle_row(d, sx, sw, y + 18, "연동 모드 미니맵 ON/OFF",  # v5.6 NEW
                   "켜면 안경 하단 3분할 오른쪽에 실제 GPS 위치·방위 기반 Heading-Up 미니맵(도로선 + 내 위치 화살표 + 나침반 N)을 그립니다. 도착 시각·남은 시간은 가운데 작은 줄로 옮깁니다 (기본 ON)",
                   True, desc_lines=3)
    d.line([(sx + 16, y + 4), (sx + sw - 16, y + 4)], fill=DIVIDER, width=1)
    y = toggle_row(d, sx, sw, y + 16, "연동 모드 분기 박스 ON/OFF",  # v5.6 NEW
                   "교차로 좌·우회전·유턴 300m 이내에는 교차로 분기 박스(꺾임 모식도 + 교차로명 + 보조 차선 4칸), 고속도로 진입·IC/JC·요금소 1km 이내에는 고속도로/IC 분기 박스(본선·진출입로 모식도 + 방면 + 권장 차선)를 가운데에 작게 띄웁니다. 평소 직진에는 완전히 숨깁니다 (기본 ON)",
                   True, desc_lines=3)
    # NEW 배지
    for yy in (y - 134,):
        pass


def draw_panel2(d, px, py, pw, ph):
    """② 안경 설정 카드 — 앱 시작 시 안경 자동 연결 + v5.6 도착 시 자동 종료."""
    rrect(d, [px, py, px + pw, py + ph], 24, fill=PANEL, outline=BORDER, width=2)
    sx, sy, sw = px + 18, py + 16, pw - 36
    rrect(d, [sx, sy, sx + sw, sy + 48], 12, fill=(28, 30, 32))
    text(d, (sx + 14, sy + 24), "세부 설정", 16, TXT, anchor="lm", bold=True)
    text(d, (sx + sw - 14, sy + 24), "Balni 내비 v5.6", 11.5, DESC, anchor="rm")

    c0 = sy + 58
    card_h = 400
    rrect(d, [sx, c0, sx + sw, c0 + card_h], 14, fill=CARD, outline=CARD_EDGE, width=1)
    text(d, (sx + 16, c0 + 22), "안경 설정", 14.5, ACCENT, anchor="lm", bold=True)

    y = toggle_row(d, sx, sw, c0 + 46, "앱 시작 시 안경 자동 연결 ON/OFF",
                   "앱을 열면 ROKID 연결(안경 스트리밍 시작 + 안경 HUD 깨우기)을 세션당 1회 자동으로 시도합니다 (기본 ON)",
                   True, desc_lines=2)
    d.line([(sx + 16, y + 8), (sx + sw - 16, y + 8)], fill=DIVIDER, width=1)
    y = toggle_row(d, sx, sw, y + 20, "도착 시 자동 종료 ON/OFF",  # v5.6 NEW (#15769)
                   "목적지에 도착하면 `도착했습니다 — 5초 후 자동 종료 (취소 가능)` 5초 카운트다운 뒤 폰 앱·안경 앱을 자동으로 닫습니다. 자체 내비 도착과 순정 내비 연동 알림(도착·목적지 도착·안내 종료)을 모두 감지합니다. 타사 순정 내비 앱 자체는 안드로이드 정책상 강제 종료할 수 없어 자체 안내 종료 후 정리됩니다 (기본 ON)",
                   True, desc_lines=5)
    d.line([(sx + 16, y + 8), (sx + sw - 16, y + 8)], fill=DIVIDER, width=1)
    # 나머지 안경 설정(요약 — 기존 항목)
    rows = [("음성 안내", True), ("도보 중앙 AR 화살표", True), ("차량 중앙 AR 안내", True),
            ("AR 애니메이션 (스르륵)", True), ("필요할 때만 차량 AR 켜기", False), ("자동 펌업 ON/OFF", True)]
    yy = y + 22
    for name, on in rows:
        text(d, (sx + 16, yy), name, 12.5, (200, 204, 206), anchor="la")
        toggle(d, sx + sw - 16 - 42, yy - 3, on, w=42, h=22)
        yy += 30


def draw_dialog(d, x, y, w):
    """③ 도착 후 자동 종료 5초 카운트다운 — 폰 다이얼로그 배너 목업."""
    h = 200
    rrect(d, [x, y, x + w, y + h], 18, fill=(32, 34, 37), outline=(70, 74, 78), width=2)
    text(d, (x + 24, y + 32), "목적지 도착", 17, TXT, anchor="lm", bold=True)
    rrect(d, [x + 24, y + 56, x + w - 24, y + 56 + 62], 10, fill=(14, 36, 24), outline=ACCENT, width=1)
    text(d, (x + w // 2, y + 87), "도착했습니다 — 5초 후 자동 종료 (취소 가능)", 16, ACCENT, anchor="mm", bold=True)
    # 취소 버튼
    bw = 96
    rrect(d, [x + w - 24 - bw, y + h - 62, x + w - 24, y + h - 22], 10, fill=(44, 48, 46), outline=(90, 94, 96), width=1)
    text(d, (x + w - 24 - bw // 2, y + h - 42), "취소", 14, TXT, anchor="mm", bold=True)
    text(d, (x + 24, y + h - 42), "남은 초: 5 → 4 → 3 → 2 → 1", 12, DESC, anchor="lm")


def draw_glasses_banner_mock(d, x, y, w):
    """③ 안경 HUD 배너 목업 (480x640 축소판)."""
    h = int(w * 640 / 480)
    rrect(d, [x, y, x + w, y + h], 12, fill=BLACK, outline=(36, 70, 50), width=2)
    sc = w / 480.0
    # 상단 칩
    rrect(d, [x + (480 - 260) / 2 * sc, y + 10 * sc, x + (480 + 260) / 2 * sc, y + 40 * sc], 4, outline=GREEN, width=2)
    text(d, (x + w / 2, y + 25 * sc), "단속 250m (50km/h)", 8, GREEN, anchor="mm", bold=True)
    # 자동 종료 배너 (autoExitBannerRect = 24,128,456,168)
    rrect(d, [x + 24 * sc, y + 128 * sc, x + 456 * sc, y + 168 * sc], 5, fill=(0, 10, 5), outline=GREEN, width=2)
    text(d, (x + w / 2, y + 148 * sc), "도착했습니다 — 5초 후 자동 종료 (취소 가능)", 7.5, GREEN, anchor="mm", bold=True)
    # 하단 3분할 띠
    rrect(d, [x + 4, y + 268 * sc, x + w - 4, y + 380 * sc], 3, outline=(24, 70, 44), width=1)
    text(d, (x + w / 2, y + 322 * sc), "하단 3분할 — 좌 속도 · 중 안내 · 우 미니맵", 7.5, (0, 180, 90), anchor="mm")
    text(d, (x + w / 2, y + h + 16), "안경 HUD — 도착했습니다 배너 (5초 카운트다운)", 11.5, TXT, anchor="mm", bold=True)
    text(d, (x + w / 2, y + h + 34), "유예 끝 → 종료 신호(axX) → finishAndRemoveTask()", 10.5, DESC, anchor="mm")


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_6/preview_phone_v5_6_settings.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)

    sheet = Image.new("RGB", (SW, SH), BG)
    d = ImageDraw.Draw(sheet)

    d.text((40, 34), "Balni 내비 v5.6", fill=ACCENT, font=font(40, True))
    d.text((392, 44), "세부 설정 — 연동 모드 미니맵 · 분기 박스 · 도착 시 자동 종료", fill=(210, 240, 222), font=font(24, True))
    d.text((40, 92), "순정 내비 알림 연동 카드에 `연동 모드 미니맵 ON/OFF`·`연동 모드 분기 박스 ON/OFF`, 안경 설정 카드에 "
                     "`도착 시 자동 종료 ON/OFF` 추가 (모두 기본 ON · EncryptedSharedPreferences 저장)",
           fill=(120, 150, 134), font=font(15))

    pw, ph = 560, 800
    gap = (SW - 3 * pw - 80) // 2
    y0 = 150
    x1 = 40
    x2 = x1 + pw + gap
    x3 = x2 + pw + gap
    draw_panel1(d, x1, y0, pw, ph)
    draw_panel2(d, x2, y0, pw, ph)

    # ③ 자동 종료 카운트다운 패널
    rrect(d, [x3, y0, x3 + pw, y0 + ph], 24, fill=PANEL, outline=BORDER, width=2)
    sx = x3 + 18
    rrect(d, [sx, y0 + 16, sx + pw - 36, y0 + 64], 12, fill=(28, 30, 32))
    d.text((sx + 14, y0 + 40), "도착 시 자동 종료 — 5초 유예", fill=TXT, font=font(16, True), anchor="lm")
    d.text((sx + pw - 36 - 14, y0 + 40), "v5.6 (#15769)", fill=DESC, font=font(11.5), anchor="rm")

    d.text((sx + 16, y0 + 88), "폰 배너 (토스트 + 취소 버튼 다이얼로그)", fill=(200, 204, 206), font=font(14, True), anchor="la")
    draw_dialog(d, sx + 16, y0 + 112, pw - 36 - 32)

    d.text((sx + 16, y0 + 320), "안경 HUD 배너", fill=(200, 204, 206), font=font(14, True), anchor="la")
    draw_glasses_banner_mock(d, sx + 16, y0 + 344, 200)

    notes = [
        "트리거",
        "· 자체 내비 도착 이벤트 (onArrived)",
        "· 순정 알림 문구 목적지 도착 / 도착 / 안내를 종료",
        "· 도착 문구 뒤 진행 중 알림이 사라질 때",
        "  (도착 19:12 ETA 문구는 제외)",
        "",
        "유예 5초 (AUTO_EXIT_DELAY_MS = 5000)",
        "· 1회만 발동 · 취소하면 종료 0건",
        "· 카운트다운 중 취소 가능",
        "",
        "유예 끝",
        "· 안경 종료 신호(axX) → finishAndRemoveTask()",
        "· 폰 오디오 양보 · 스트리밍·GPS·WakeLock 해제",
        "  → stopSelf() + finishAndRemoveTask()",
        "",
        "※ 타사 순정 내비 앱 자체는 안드로이드 보안",
        "   정책상 강제 종료 불가 — 순정 앱은 자체 안내",
        "   종료 후 우리 앱만 정리합니다",
    ]
    ny = y0 + 346
    for ln in notes:
        bold = ln in ("트리거", "유예 5초 (AUTO_EXIT_DELAY_MS = 5000)", "유예 끝")
        col = (190, 210, 200) if bold else (140, 165, 150)
        d.text((sx + 232, ny), ln, fill=col, font=font(11 if not bold else 11.5, bold))
        ny += 17

    banner = ("`연동 모드 미니맵 ON/OFF` · `연동 모드 분기 박스 ON/OFF` · `도착 시 자동 종료 ON/OFF` — 모두 기본 ON · "
              "EncryptedSharedPreferences 저장 · 기존 v5.5 기능 100% 보존")
    rrect(d, [40, SH - 78, SW - 40, SH - 26], 14, fill=(10, 20, 15), outline=BORDER, width=1)
    d.text((SW // 2, SH - 52), banner, fill=(150, 200, 175), font=font(16, True), anchor="mm")

    sheet.save(out)
    print(f"saved {out} ({sheet.size[0]}x{sheet.size[1]})")


if __name__ == "__main__":
    main()
