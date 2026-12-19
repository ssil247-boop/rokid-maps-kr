#!/usr/bin/env python3
"""
v5.4 폰 앱 예상화면 — **순정 내비 알림 연동 ON/OFF · 보조 차선 힌트 ON/OFF · 알림 접근 권한 안내**.

  preview_phone_v5_4_mirror.png (1920x1080)
    ① 연동 OFF (기본) — `순정 내비 알림 연동 ON/OFF` 스위치 OFF · 알림 접근 권한 필요 · 지원 앱 4종 · 보조 차선 힌트 ON
    ② ON 시도 → 알림 접근 권한 안내 다이얼로그 (`설정으로 이동` → 허용 후 돌아오면 자동 ON)
    ③ 연동 ON (권한 허용됨) — `알림 접근 권한: 허용됨 · 연동 ON` · 안경 HUD 요약

사용: python3 tools/phone_preview_v254.py [출력파일]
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
ACCENT_DIM = (0, 140, 84)
ORANGE = (255, 183, 77)
DIVIDER = (44, 46, 48)
THUMB_OFF = (120, 120, 120)
TRACK_OFF = (66, 66, 66)


def font(size, bold=False):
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


def toggle(d, x, y, on, w=52, h=30):
    """안드로이드 Switch 모양."""
    track = (0, 150, 90) if on else TRACK_OFF
    rrect(d, [x, y, x + w, y + h], h // 2, fill=track)
    r = h // 2 - 3
    cx = x + w - h // 2 if on else x + h // 2
    d.ellipse([cx - r, y + h // 2 - r, cx + r, y + h // 2 + r],
              fill=ACCENT if on else THUMB_OFF)


def phone_panel(px, py, pw, ph, state):
    """state: 'off' | 'dialog' | 'on'"""
    d = ImageDraw.Draw(SHEET)
    rrect(d, [px, py, px + pw, py + ph], 26, fill=PANEL, outline=BORDER, width=2)
    # 안드로이드 폰 화면 (390 폭 기준 디자인을 0.92 배율로)
    sx = px + 18
    sy = py + 18
    sw = pw - 36
    # 헤더
    rrect(d, [sx, sy, sx + sw, sy + 54], 14, fill=(28, 30, 32))
    text(d, (sx + 16, sy + 27), "세부 설정", 17, TXT, anchor="lm", bold=True)
    text(d, (sx + sw - 16, sy + 27), "Balni 내비 v5.4", 12, DESC, anchor="rm")

    # 순정 내비 알림 연동 카드
    c0 = sy + 68
    card_h = 326
    rrect(d, [sx, c0, sx + sw, c0 + card_h], 16, fill=CARD, outline=CARD_EDGE, width=1)
    text(d, (sx + 18, c0 + 22), "순정 내비 알림 연동", 15, ACCENT, anchor="lm", bold=True)

    # 스위치 행
    y = c0 + 52
    text(d, (sx + 18, y), "순정 내비 알림 연동 ON/OFF", 15, TXT, anchor="la", bold=True)
    on = state in ("on",)
    toggle(d, sx + sw - 70, y - 4, on)
    desc = ("켜면 네이버지도·티맵·카카오내비·카카오맵의 진행 중 알림을 안경 하단 3분할 HUD로 "
            "미러링합니다. 음성·과속 경고는 순정 앱이 그대로 내고, 자체 음성·경고음은 자동으로 끕니다 "
            "(기본 OFF · 기존 자체 내비 동작 그대로)")
    for i, ln in enumerate(wrap(d, desc, 11.5, sw - 36)[:3]):
        text(d, (sx + 18, y + 24 + i * 17), ln, 11.5, DESC, anchor="la")

    # 권한 상태 줄 + 버튼
    y2 = y + 94
    if state == "on":
        st_txt, st_col, btn = "알림 접근 권한: 허용됨 · 연동 ON", (102, 187, 106), "허용됨"
        btn_col, btn_txt_col = (42, 46, 44), (110, 140, 120)
    else:
        st_txt, st_col, btn = "알림 접근 권한: 필요 — 설정에서 Balni 내비를 허용하세요", ORANGE, "설정으로 이동"
        btn_col, btn_txt_col = (42, 42, 44), ACCENT
    text(d, (sx + 18, y2 + 14), st_txt, 11.5, st_col, anchor="lm", bold=True)
    bw = 104
    rrect(d, [sx + sw - 18 - bw, y2, sx + sw - 18, y2 + 32], 8, fill=btn_col, outline=(70, 74, 76), width=1)
    text(d, (sx + sw - 18 - bw / 2, y2 + 16), btn, 11.5, btn_txt_col, anchor="mm", bold=True)

    # 지원 앱
    y3 = y2 + 42
    apps = "지원 앱: 네이버지도 · 티맵 · 카카오내비 · 카카오맵\n(진행 중 알림만 읽음 — 접근성 서비스·화면 크롤링 없음)"
    for i, ln in enumerate(apps.split("\n")):
        text(d, (sx + 18, y3 + i * 17), ln, 11.5, DESC if i else (170, 180, 175), anchor="la",
             bold=(i == 0))

    # 구분선
    d.line([(sx + 18, c0 + 216), (sx + sw - 18, c0 + 216)], fill=DIVIDER, width=1)

    # 보조 차선 힌트 스위치
    y4 = c0 + 236
    text(d, (sx + 18, y4), "보조 차선 힌트 ON/OFF", 15, TXT, anchor="la", bold=True)
    toggle(d, sx + sw - 70, y4 - 4, True)
    hint_desc = ("회전 300m 이내에만 초단순 4칸 보조 차선을 띄우고 직진 중에는 가운데 60%를 비웁니다. "
                 "카카오 REST 키가 있으면 경량 보조 조회(캐시·쿨다운)로 확인하고, 없거나 실패·불일치면 "
                 "단순 방향 힌트(우회전 → 우측 차선)로 폴백합니다 (기본 ON)")
    for i, ln in enumerate(wrap(d, hint_desc, 11.5, sw - 36)[:3]):
        text(d, (sx + 18, y4 + 24 + i * 17), ln, 11.5, DESC, anchor="la")

    # 하단 요약 박스 (안경 HUD)
    by = c0 + card_h + 16
    rrect(d, [sx, by, sx + sw, by + 122], 14, fill=(18, 30, 24), outline=(30, 90, 60), width=1)
    text(d, (sx + 16, by + 20), "안경 HUD (연동 모드)", 13, ACCENT, anchor="lm", bold=True)
    lines = [
        "상단: 단속/공사 칩 (순정 알림 1순위 → 경찰청 DB 보완) · 84% 배터리",
        "가운데 60%: 직진 완전 비움 · 회전 300m 이내 보조 차선 4칸",
        "하단 3분할: 속도·제한속도·● 순정 연동 ON / 회전·거리·교차로·출처 / 도착시각·남은시간·나침반 N",
        "자체 TTS·경고음 자동 음소거 — 순정 앱 음성만 들립니다 (소리 중복 0건)",
    ]
    for i, ln in enumerate(lines):
        text(d, (sx + 16, by + 42 + i * 19), "· " + ln, 11, (150, 195, 170), anchor="la")

    # 상태별 캡션
    cap = {
        "off": ("① 연동 OFF (기본)", "기존 v5.3 자체 내비 동작을 100% 그대로 보존 · 권한 필요 안내", ORANGE),
        "dialog": ("② ON 시도 → 알림 접근 권한 안내", "미허용이면 다이얼로그 → `설정으로 이동` → 허용 후 돌아오면 자동 ON", ACCENT),
        "on": ("③ 연동 ON (권한 허용됨)", "알림 접근 권한 허용 · 안경 하단 3분할 연동 HUD · 보조 차선 힌트 ON", ACCENT),
    }[state]
    text(d, (px + pw // 2, py + ph + 26), cap[0], 19, (225, 250, 235), anchor="mm", bold=True)
    text(d, (px + pw // 2, py + ph + 54), cap[1], 13, (140, 170, 155), anchor="mm")

    if state == "dialog":
        # 어두운 오버레이 + 다이얼로그
        ov = Image.new("RGBA", SHEET.size, (0, 0, 0, 0))
        od = ImageDraw.Draw(ov)
        od.rectangle([px + 4, py + 4, px + pw - 4, py + ph - 4], fill=(0, 0, 0, 150))
        SHEET.alpha_composite(ov) if SHEET.mode == "RGBA" else SHEET.paste(
            Image.alpha_composite(SHEET.convert("RGBA"), ov).convert("RGB"))
        dlg_w, dlg_h = sw - 24, 300
        dx = px + (pw - dlg_w) // 2
        dy = py + 250
        rrect(d, [dx, dy, dx + dlg_w, dy + dlg_h], 18, fill=(32, 34, 36), outline=(80, 86, 88), width=2)
        text(d, (dx + 24, dy + 34), "알림 접근 권한이 필요합니다", 16, TXT, anchor="lm", bold=True)
        msg = ("순정 내비 알림 연동을 켜려면 Balni 내비가 네이버지도·티맵·카카오내비·카카오맵의 "
               "진행 중 알림을 읽을 수 있어야 합니다.\n\n"
               "다음 화면에서 [Balni 내비]의 알림 접근을 허용해 주세요. "
               "접근성 서비스나 화면 크롤링은 사용하지 않습니다.")
        yy = dy + 62
        for ln in wrap(d, msg, 12.5, dlg_w - 48):
            text(d, (dx + 24, yy), ln, 12.5, (190, 196, 200), anchor="la")
            yy += 19
        # 버튼
        bw2 = 108
        by2 = dy + dlg_h - 56
        text(d, (dx + dlg_w - 24 - bw2 - 16, by2 + 18), "취소", 13, (150, 156, 160), anchor="mm", bold=True)
        rrect(d, [dx + dlg_w - 24 - bw2, by2, dx + dlg_w - 24, by2 + 38], 9, fill=(0, 150, 90))
        text(d, (dx + dlg_w - 24 - bw2 / 2, by2 + 19), "설정으로 이동", 13, (8, 20, 14), anchor="mm", bold=True)
    return d


SHEET = Image.new("RGB", (SW, SH), BG)


def main():
    global SHEET
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/downloads/balni_v5_4/preview_phone_v5_4_mirror.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    SHEET = Image.new("RGB", (SW, SH), BG)
    d = ImageDraw.Draw(SHEET)

    # 제목
    text(d, (40, 34), "Balni 내비 v5.4", 40, ACCENT, anchor="la", bold=True)
    text(d, (392, 44), "순정 내비 알림 연동 ON/OFF · 보조 차선 힌트", 24, (210, 240, 222), anchor="la", bold=True)
    text(d, (40, 92), "세부 설정 → `순정 내비 알림 연동` 카드 — 기본 OFF(기존 v5.3 자체 내비 그대로) · "
                      "ON 시 알림 접근 권한 확인 → 안내 다이얼로그 + 설정 화면 바로가기 · 지원 앱 4종 · 보조 차선 힌트 ON/OFF",
         15, (120, 150, 134), anchor="la")

    pw, ph = 560, 800
    gap = (SW - 3 * pw - 80) // 2
    for i, st in enumerate(["off", "dialog", "on"]):
        px = 40 + i * (pw + gap)
        phone_panel(px, 140, pw, ph, st)

    # 하단 배너
    banner = ("순정 알림 출처: 네이버지도(com.nhn.android.nmap) · 티맵(com.skt.tmap.ku) · "
              "카카오내비(com.locnall.KimGiSa) · 카카오맵(net.daum.android.map) — 순수 NotificationListenerService · "
              "접근성 서비스·화면 크롤링 0 · 키 하드코딩 0")
    rrect(d, [40, SH - 78, SW - 40, SH - 26], 14, fill=(10, 20, 15), outline=(30, 60, 44), width=1)
    text(d, (SW // 2, SH - 52), banner, 15.5, (150, 200, 175), anchor="mm", bold=True)

    SHEET.save(out)
    # 픽셀 검증 — 세 패널의 스위치/버튼/다이얼로그 존재
    import numpy as np
    a = np.asarray(SHEET).astype(int)

    def green(box):
        x0, y0, x1, y1 = box
        sub = a[y0:y1, x0:x1, :]
        return int(((sub[..., 1] >= 150) & (sub[..., 0] <= 80) & (sub[..., 2] <= 140)).sum())

    for i in range(3):
        px = 40 + i * (pw + gap)
        assert green((px, 140, px + pw, 140 + ph)) > 3000, f"패널 {i} 배경/스위치 부족"
    # ② 다이얼로그 영역 존재
    px2 = 40 + (pw + gap)
    assert green((px2 + 30, 380, px2 + pw - 30, 700)) > 500, "② 권한 다이얼로그 없음"
    print(f"saved {out} ({SW}x{SH})")


if __name__ == "__main__":
    main()
