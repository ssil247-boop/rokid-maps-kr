#!/usr/bin/env python3
"""
v4.5 폰 앱 예상화면 — **메인 헤더 스트리밍 칩 버튼(⚙️ 왼쪽) · 설정 펌업 탭 읽기 전용 상태**.

  ① 메인 (스트리밍 OFF)  — 헤더: Balni 내비 · [스트리밍 OFF 칩] · ⚙️ / 검색창 · 집/회사 · 이동수단
  ② 메인 (스트리밍 ON)   — 헤더: [스트리밍 ON 칩(초록)] — 목적지 선택 후 `길안내 시작` 활성
  ③ 설정 · 펌업 탭        — 스트리밍 버튼 중복 없이 읽기 전용 상태 카드 + 안경 연결/펌업

사용: python3 tools/phone_preview_v245.py screenshots/preview_phone_v4_5_main.png
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import phone_preview_v238 as v38  # noqa: E402
import phone_preview_v240 as v40  # noqa: E402
import phone_preview_v244 as v244  # noqa: E402

W, H = v38.W, v38.H
GAP, CAP = v38.GAP, v38.CAP
BG = (18, 18, 18)
TXT = (224, 224, 224)
DESC = (117, 117, 117)
ACCENT = (0, 230, 118)
S = W / 390.0


def dp(v):
    return int(round(v * S))


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v40.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def rounded(d, box, radius, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=width)


def render_main(stream_on=False, with_destination=True):
    img = v244.draw_main_map()
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)

    # 헤더
    d.rounded_rectangle([24, 26, W - 24, 26 + dp(84)], radius=dp(22), fill=(16, 20, 24, 205))
    text(d, (46, 40), "Balni 내비", 56, (255, 255, 255, 255), bold=True)
    text(d, (46, 98), "지도 · 길안내", 30, (0, 230, 118, 255))

    # ⚙️ 설정 버튼
    gb = [W - 46 - dp(46), 44, W - 46, 44 + dp(46)]
    rounded(d, gb, dp(12), fill=(31, 36, 41, 240), outline=(52, 59, 66, 255), width=2)
    v244.draw_gear(d, (gb[0] + gb[2]) // 2, (gb[1] + gb[3]) // 2, dp(15), (255, 255, 255, 255))

    # v4.5: 메인 헤더 스트리밍 칩(⚙️ 왼쪽) — OFF(어두운 회색) / ON(초록)
    chip_w = dp(96)
    chip_h = dp(40)
    cx1 = gb[0] - dp(8)
    cx0 = cx1 - chip_w
    cy0 = 44 + (dp(46) - chip_h) // 2
    cy1 = cy0 + chip_h
    if stream_on:
        rounded(d, [cx0, cy0, cx1, cy1], dp(20), fill=(0, 230, 118, 255))
        label, fg = "스트리밍 ON", (0, 0, 0, 255)
    else:
        rounded(d, [cx0, cy0, cx1, cy1], dp(20), fill=(37, 42, 46, 245), outline=(58, 67, 75, 255), width=2)
        label, fg = "스트리밍 OFF", (176, 190, 197, 255)
    # 안테나 신호 모양(이모지 대신 도형)
    ax, ay = cx0 + dp(13), (cy0 + cy1) // 2
    d.ellipse([ax - dp(3), ay - dp(3), ax + dp(3), ay + dp(3)], fill=fg)
    for r in (dp(7), dp(11)):
        d.arc([ax - r, ay - r, ax + r, ay + r], start=-55, end=55, fill=fg, width=3)
    text(d, (ax + dp(15), (cy0 + cy1) // 2), label, 28, fg, anchor="lm", bold=True)

    # ── 하단 시트 ────────────────────────────────────────────────
    has_route = stream_on and with_destination
    sheet_top = H - dp(392 if has_route else 292)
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

    # 집/회사 원터치
    cw = (W - dp(28) - dp(8)) // 2
    ch = dp(52)
    for i, lab in enumerate(["우리집", "회사"]):
        x0 = dp(14) + i * (cw + dp(8))
        rounded(d, [x0, y, x0 + cw, y + ch], dp(14), fill=(23, 37, 27, 240), outline=(27, 94, 32, 255), width=2)
        text(d, (x0 + dp(12), y + dp(8)), lab, 38, (255, 255, 255, 255), bold=True)
        text(d, (x0 + dp(12), y + dp(32)), "탭해서 저장", 27, (150, 156, 160, 255))
    y += ch + dp(10)

    # 이동수단
    modes = ["차량", "도보", "대중교통"]
    mw = (W - dp(28)) // 3
    for i, lab in enumerate(modes):
        on = (i == 0)
        cx = dp(14) + i * mw + dp(22)
        cy = y + dp(16)
        d.ellipse([cx - dp(11), cy - dp(11), cx + dp(11), cy + dp(11)],
                  outline=(0, 230, 118, 255), width=5, fill=(0, 230, 118, 255) if on else (18, 22, 26, 255))
        if on:
            d.ellipse([cx - dp(4), cy - dp(4), cx + dp(4), cy + dp(4)], fill=(0, 0, 0, 255))
        text(d, (cx + dp(18), cy), lab, 38, (255, 255, 255, 255) if on else (200, 200, 200, 255), anchor="lm", bold=on)
    y += dp(44)

    if has_route:
        rc = [dp(14), y, W - dp(14), y + dp(92)]
        rounded(d, rc, dp(16), fill=(18, 48, 28, 250), outline=(0, 150, 80, 255), width=2)
        text(d, (rc[0] + dp(14), rc[1] + dp(10)), "인천시청, 인천 남동구 정각로 29", 38, (255, 255, 255, 255), bold=True)
        text(d, (rc[0] + dp(14), rc[1] + dp(48)), "차량 · 18분 · 5.2km · 추천 도로", 32, (129, 199, 132, 255))
        y = rc[3] + dp(10)
        bh = dp(46)
        widths = [0.46, 0.32, 0.22]
        labels = [("길안내 시작", (0, 230, 118, 255), (0, 0, 0, 255)),
                  ("가상 테스트", (27, 58, 27, 255), (105, 240, 174, 255)),
                  ("저장", (42, 42, 42, 255), (255, 214, 0, 255))]
        bx = dp(14)
        for i, (lab, bgc, fg) in enumerate(labels):
            bw = int((W - dp(28)) * widths[i]) - (dp(6) if i < 2 else 0)
            rounded(d, [bx, y, bx + bw, y + bh], dp(12), fill=bgc)
            text(d, (bx + bw // 2, y + bh // 2), lab, 36 if i == 0 else 33, fg, anchor="mm", bold=(i == 0))
            bx += bw + dp(6)
        y += bh + dp(8)
        status = "안경으로 스트리밍 중 — 목적지를 검색하세요"
    else:
        status = "스트리밍 OFF — 위쪽 스트리밍 버튼을 눌러 켜세요"
    text(d, (W // 2, y + dp(8)), status, 26,
         (0, 230, 118, 255) if stream_on else (138, 143, 152, 255), anchor="mm")

    return Image.alpha_composite(img.convert("RGBA"), ov).convert("RGB")


def render_update_panel():
    """설정 > 펌업 탭: btnStart 중복 버튼 없음 — 읽기 전용 스트리밍 상태 카드 + 안경 연결/펌업."""
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)

    back = [dp(10), dp(12), dp(10) + dp(44), dp(12) + dp(44)]
    rounded(d, back, dp(12), fill=(31, 36, 41), outline=(52, 59, 66), width=2)
    text(d, ((back[0] + back[2]) // 2, (back[1] + back[3]) // 2), "←", 46, (255, 255, 255), anchor="mm")
    text(d, (dp(10) + dp(44) + dp(10), (back[1] + back[3]) // 2), "설정", 52, (255, 255, 255), anchor="lm", bold=True)

    tabs = [("세부 설정", False), ("API 입력", False), ("펌업", True), ("후원", False)]
    tw = (W - dp(24)) // 4
    ty = back[3] + dp(10)
    th = dp(38)
    for i, (lab, on) in enumerate(tabs):
        bx0 = dp(12) + i * tw + dp(3)
        bx1 = dp(12) + (i + 1) * tw - dp(3)
        rounded(d, [bx0, ty, bx1, ty + th], dp(14), fill=(0, 230, 118) if on else (34, 39, 45),
                outline=None if on else (52, 59, 66), width=2)
        text(d, ((bx0 + bx1) // 2, ty + th // 2), lab, 31, (0, 0, 0) if on else TXT, anchor="mm", bold=on)

    y = ty + th + dp(18)
    text(d, (dp(22), y), "안경 연결 · 펌업", 26, (158, 158, 158))
    y += dp(26)

    # 읽기 전용 스트리밍 상태 카드 (v4.5 — 버튼 없음)
    rounded(d, [dp(12), y, W - dp(12), y + dp(58)], dp(16), fill=(30, 30, 30), outline=(42, 42, 42), width=2)
    text(d, (dp(28), y + dp(29)), "스트리밍 ON — 메인 화면 위쪽 버튼에서 끌 수 있습니다", 30,
         (0, 230, 118), anchor="lm", bold=True)
    y += dp(70)

    # 안경 상태 바
    rounded(d, [dp(12), y, W - dp(12), y + dp(58)], dp(16), fill=(30, 30, 30), outline=(42, 42, 42), width=2)
    d.ellipse([dp(26), y + dp(23), dp(38), y + dp(35)], fill=(0, 230, 118))
    text(d, (dp(48), y + dp(29)), "연결됨: Rokid · 배터리 80%", 31, TXT, anchor="lm")
    rounded(d, [W - dp(130), y + dp(12), W - dp(26), y + dp(46)], dp(10), fill=(42, 42, 42))
    text(d, (W - dp(78), y + dp(29)), "변경", 28, (0, 230, 118), anchor="mm")
    y += dp(68)

    # 위치 상태 바
    rounded(d, [dp(12), y, W - dp(12), y + dp(50)], dp(16), fill=(30, 30, 30), outline=(42, 42, 42), width=2)
    d.ellipse([dp(26), y + dp(20), dp(36), y + dp(30)], fill=(0, 230, 118))
    text(d, (dp(46), y + dp(25)), "위치 수신 중 (정확도 12m)", 29, TXT, anchor="lm")
    y += dp(62)

    # 앱 · 안경 업데이트 카드
    rounded(d, [dp(12), y, W - dp(12), y + dp(250)], dp(16), fill=(30, 30, 30), outline=(42, 42, 42), width=2)
    text(d, (dp(28), y + dp(32)), "앱 · 안경 업데이트", 28, (158, 158, 158), anchor="lm")
    text(d, (dp(28), y + dp(80)), "업데이트 확인 전", 30, (0, 230, 118), anchor="lm")
    text(d, (dp(28), y + dp(112)), "안경 버전 미확인", 24, DESC, anchor="lm")
    rounded(d, [dp(28), y + dp(130), W - dp(28), y + dp(182)], dp(12), fill=(27, 94, 32))
    text(d, (W // 2, y + dp(156)), "업데이트 확인 · 자동 펌업", 31, (255, 255, 255), anchor="mm")
    rounded(d, [dp(28), y + dp(194), W - dp(140), y + dp(232)], dp(10), fill=(38, 50, 56))
    text(d, ((dp(28) + W - dp(140)) // 2, y + dp(213)), "안경 자동 펌업", 27, (255, 255, 255), anchor="mm")
    v40.draw_switch(d, W - dp(118), y + dp(201), dp(50), dp(28), True)
    return img


def verify(off_img, on_img, upd_img):
    off = np.asarray(off_img).astype(int)
    on = np.asarray(on_img).astype(int)
    up = np.asarray(upd_img).astype(int)
    # 헤더 영역: OFF 칩은 회색, ON 칩은 초록
    hy0, hy1 = 40, 40 + dp(54)
    green = lambda a: (a[..., 1] > 150) & (a[..., 0] < 90) & (a[..., 2] < 140)
    assert int(green(on)[hy0:hy1, :].sum()) > 1500, "ON 헤더에 초록 스트리밍 칩이 없다"
    # OFF 칩 영역(오른쪽 ⚙️ 왼쪽)은 초록이 아니라 회색이어야 한다
    chip_zone_off = off[hy0:hy1, W - dp(200):W - dp(96)]
    assert green(chip_zone_off).sum() == 0, "OFF 칩이 초록색이면 안 된다"
    assert chip_zone_off.mean() < 200, "OFF 칩 영역이 너무 밝다"
    # ON 화면: 길안내 시작 초록 버튼 존재 + 스트리밍 ON 유지(헤더 초록 유지)
    assert int(green(on)[H - dp(560):, :].sum()) > 5000, "길안내 시작 초록 버튼 없음"
    # 설정 펌업 탭: 초록 상태 카드 글자 + 초록 탭 존재, 버튼형 초록 큰 사각형은 탭/업데이트 버튼뿐
    assert int(green(up)[dp(100):dp(180), :].sum()) > 2000, "펌업 탭 선택 초록 없음"
    assert int(green(up)[dp(200):, :].sum()) > 1500, "스트리밍 상태 카드 글자 없음"
    return int(green(on)[hy0:hy1].sum()), int(green(up)[dp(200):].sum())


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
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_phone_v4_5_main.png"
    off = render_main(stream_on=False, with_destination=False)
    on = render_main(stream_on=True, with_destination=True)
    upd = render_update_panel()
    g_on, g_upd = verify(off, on, upd)
    save_sheet([
        (off, "① v4.5 메인(스트리밍 OFF) — 헤더 ⚙️ 왼쪽에 [스트리밍 OFF] 칩 · 설정 창 밖 상시 노출"),
        (on, "② v4.5 메인(스트리밍 ON) — 초록 [스트리밍 ON] 칩 · 목적지 선택 후 길안내 시작 활성"),
        (upd, "③ v4.5 설정 · 펌업 — 스트리밍 버튼 중복 없이 읽기 전용 상태 카드만"),
    ], out)
    print(f"pixel check OK — ON chip green px {g_on}, update green px {g_upd}")


if __name__ == "__main__":
    main()
