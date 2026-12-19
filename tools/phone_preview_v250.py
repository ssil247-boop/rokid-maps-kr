#!/usr/bin/env python3
"""
v5.0 폰 앱 예상화면 — **모의주행 버튼 · 2.5D 차선 분기 다이어그램 · 터널 아치 포털 · 주의 배지 · 신호등 배너**.

  ① 내비 중 — `🚦 [▲ 진행 12s] 직진 · 참고용 · 실제 신호등 확인 필수` 배너 +
     `만수사거리 우회전 · 180m` 2.5D 차선 분기 다이어그램(3차선 우회전 강조, 오른쪽 분기 곡선)
  ② 내비 중 — 터널 아치 포털 그래픽 카드(`∩` 아치 + 내부 원근선 + ▲) + `원이시루 터널 진입 280m`
  ③ 내비 중 — `⚠ 사고다발 구간 300m 전` 주의 배너(급커브·사고다발 배지)
  ④ 메인 화면 — `🧪 모의주행` 버튼(가상 테스트 → 모의주행 명칭 통일)

사용: python3 tools/phone_preview_v250.py screenshots/preview_phone_v5_0_main.png
"""
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import phone_preview_v238 as v38  # noqa: E402
import phone_preview_v240 as v40  # noqa: E402
import phone_preview_v246 as v46  # noqa: E402
import phone_preview_v245 as v245  # noqa: E402

W, H = v38.W, v38.H
GAP, CAP = v38.GAP, v38.CAP
BG = (18, 18, 18)
ACCENT = (0, 230, 118)
CARD_BG = (11, 26, 20, 230)
GREEN = (0, 230, 118)
S = W / 390.0


def dp(v):
    return int(round(v * S))


def text(d, xy, s, size, fill, anchor="la", bold=False):
    v40.text(d, xy, s, size, fill, anchor=anchor, bold=bold)


def draw_lane_branch_card(img, label="만수사거리 우회전", dist="180m", lanes=("S", "S", "R"),
                          highlight=(2,), side="right"):
    """LaneBranchDiagramView.draw 와 같은 규칙으로 210dp x 156dp 카드를 하단 가운데에 그린다."""
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    cw, ch = dp(210), dp(156)
    x0, y1 = (W - cw) // 2, H - dp(18)
    y0 = y1 - ch
    d.rounded_rectangle([x0, y0, x0 + cw, y1], radius=dp(12), fill=CARD_BG)
    d.rounded_rectangle([x0 + 1, y0 + 1, x0 + cw - 1, y1 - 1], radius=dp(12), outline=GREEN, width=max(2, dp(1.6)))
    pad = dp(12)
    text(d, (x0 + pad, y0 + pad), label, 13 * S, (255, 255, 255, 255), bold=True)
    dw = d.textlength(dist, font=v245.v40.font(int(11 * S)))
    text(d, (x0 + cw - pad - dw, y0 + pad + dp(2)), dist, 11 * S, (165, 214, 167, 255))

    top = y0 + pad + dp(20)
    bottom = y1 - pad
    cx = x0 + cw / 2.0
    draw_h = bottom - top
    half_b, half_t = cw * 0.30, cw * 0.075
    vy = top + draw_h * 0.10
    d.polygon([(cx - half_b, bottom), (cx - half_t, vy), (cx + half_t, vy), (cx + half_b, bottom)],
              fill=(38, 50, 56, 255))

    n = len(lanes)

    def x_at(i, t):
        half = half_t + (half_b - half_t) * t
        return cx + half * ((i / n) * 2 - 1)

    for i in range(n):
        if i in highlight:
            d.polygon([(x_at(i, 1), bottom), (x_at(i, 0.12), vy + draw_h * 0.12),
                       (x_at(i + 1, 0.12), vy + draw_h * 0.12), (x_at(i + 1, 1), bottom)],
                      fill=(0, 230, 118, 85))
    for i in range(1, n):
        # 점선 차선 경계
        for k in range(0, 10, 2):
            t0, t1 = 0.10 + k * 0.09, 0.10 + (k + 1) * 0.09
            d.line([(x_at(i, t0), vy + draw_h * t0), (x_at(i, t1), vy + draw_h * t1)],
                   fill=(84, 110, 122, 255), width=max(1, dp(1.2)))

    # 강조 차로 위 흐르는 화살표(▲) 2개
    for i in highlight:
        xs_b = (x_at(i, 1) + x_at(i + 1, 1)) / 2
        xs_t = (x_at(i, 0.35) + x_at(i + 1, 0.35)) / 2
        s0 = (half_b / n) * 0.42
        for k in (0, 1):
            t = 0.72 - k * 0.26
            ax = xs_t + (xs_b - xs_t) * ((t - 0.35) / 0.65)
            ay = vy + draw_h * t
            s = s0 * (1.0 - (t - 0.4) * 0.6 if t > 0.4 else 1.0)
            d.polygon([(ax, ay - s), (ax - s * 0.72, ay + s * 0.45), (ax, ay + s * 0.05),
                       (ax + s * 0.72, ay + s * 0.45)], fill=GREEN)

    # 분기 도로 — IC/JC 진출·좌우회전
    if side != "straight":
        sgn = -1.0 if side == "left" else 1.0
        split_y = top + draw_h * 0.52
        sx = cx + sgn * half_b * 0.55
        ex = cx + sgn * cw * 0.40
        ey = top + draw_h * 0.08
        pts = []
        for k in range(21):
            t = k / 20.0
            # quadratic bezier (sx, split_y+0.22h) → ctrl → (ex, ey)
            p0 = (sx, split_y + draw_h * 0.22)
            p1 = (sx + sgn * cw * 0.05, split_y)
            p2 = (ex, ey)
            bx = (1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t ** 2 * p2[0]
            by = (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t ** 2 * p2[1]
            pts.append((bx, by))
        d.line(pts, fill=GREEN, width=max(2, int(dp(3.2))), joint="curve")
        hs = dp(8)
        d.polygon([(ex, ey - dp(4)), (ex - hs, ey + dp(12)), (ex + hs, ey + dp(12))], fill=GREEN)

    out = Image.alpha_composite(img.convert("RGBA"), ov).convert("RGB")
    return out, (x0, y0, x0 + cw, y1)


def draw_tunnel_portal_card(img, title="원이시루 터널 진입", y_top=None):
    """TunnelPortalView — 배너 아래 아치형 터널 입구 포털 카드."""
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    x0, x1 = 24, W - 24
    h = dp(56)
    if y_top is None:
        y_top = 26 + dp(150) + dp(8) + dp(38) + dp(6)
    y1 = y_top + h
    d.rounded_rectangle([x0, y_top, x1, y1], radius=dp(10), fill=CARD_BG)
    pad = dp(8)
    ph = h - pad * 2
    pw = min(ph * 1.5, (x1 - x0) * 0.30)
    cx = x0 + pad + pw / 2
    top, bottom = y_top + pad, y1 - pad
    outer_r = min(ph / 2, pw * 0.36)
    inner_r = outer_r * 0.62
    # 외곽 아치 ∩
    d.arc([cx - outer_r, top, cx + outer_r, top + 2 * outer_r], 180, 360, fill=GREEN, width=max(2, dp(2.4)))
    d.line([(cx - outer_r, top + outer_r), (cx - outer_r, bottom)], fill=GREEN, width=max(2, dp(2.4)))
    d.line([(cx + outer_r, top + outer_r), (cx + outer_r, bottom)], fill=GREEN, width=max(2, dp(2.4)))
    # 내부 아치
    itop = top + (outer_r - inner_r)
    d.arc([cx - inner_r, itop, cx + inner_r, itop + 2 * inner_r], 180, 360, fill=GREEN + (150,), width=max(1, dp(1.4)))
    d.line([(cx - inner_r, itop + inner_r), (cx - inner_r, bottom)], fill=GREEN + (150,), width=max(1, dp(1.4)))
    d.line([(cx + inner_r, itop + inner_r), (cx + inner_r, bottom)], fill=GREEN + (150,), width=max(1, dp(1.4)))
    # 내부 원근 선
    d.line([(cx - inner_r * 0.42, bottom), (cx - inner_r * 0.28, itop + inner_r * 0.55)], fill=GREEN + (150,), width=max(1, dp(1.4)))
    d.line([(cx + inner_r * 0.42, bottom), (cx + inner_r * 0.28, itop + inner_r * 0.55)], fill=GREEN + (150,), width=max(1, dp(1.4)))
    # 진행 화살표 ▲
    ay = bottom - (bottom - (top + outer_r)) * 0.40
    s = inner_r * 0.55
    d.polygon([(cx, ay - s * 0.75), (cx - s * 0.58, ay + s * 0.42), (cx, ay + s * 0.10),
               (cx + s * 0.58, ay + s * 0.42)], fill=GREEN)
    # 글자
    tx = x0 + pad + pw + dp(12)
    text(d, (tx, y_top + h * 0.42), title, 14 * S, GREEN + (255,), anchor="lm", bold=True)
    text(d, (tx, y_top + h * 0.74), "아치형 터널 입구 · 전방 터널 진입", 11 * S, (165, 214, 167, 255), anchor="lm")
    out = Image.alpha_composite(img.convert("RGBA"), ov).convert("RGB")
    return out, (x0, y_top, x1, y1)


def render_main_v50():
    """메인 화면 — v4.5 메인에 `모의주행` 버튼으로 교체."""
    img = v245.render_main(stream_on=True, with_destination=True).convert("RGB")
    ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    sheet_top = H - dp(392)
    y = sheet_top + dp(14)
    y += dp(48) + dp(9)
    y += dp(52) + dp(10)
    y += dp(44)
    y += dp(92) + dp(10)
    bh = dp(46)
    widths = [0.46, 0.32, 0.22]
    bw0 = int((W - dp(28)) * widths[0]) - dp(6)
    bx = dp(14) + bw0 + dp(6)
    bw = int((W - dp(28)) * widths[1]) - dp(6)
    d.rounded_rectangle([bx, y, bx + bw, y + bh], radius=dp(12), fill=(27, 58, 27, 255))
    text(d, (bx + bw // 2, y + bh // 2), "🧪 모의주행" if False else "모의주행", 33, (105, 240, 174, 255), anchor="mm")
    out = Image.alpha_composite(img.convert("RGBA"), ov).convert("RGB")
    return out, (bx, y, bx + bw, y + bh)


def verify(p1, p2, p3, p4, card_box, portal_box, btn_box, main_before):
    def bright_in(p, box, min_g=170, max_r=60):
        a = np.asarray(p).astype(int)
        sub = a[box[1]:box[3], box[0]:box[2], :]
        return int(((sub[..., 1] >= min_g) & (sub[..., 0] <= max_r)).sum())

    lane_px = bright_in(p1, card_box)
    assert lane_px > 4000, f"① 2.5D 분기 카드 초록 화소 부족 {lane_px}"
    # 카드 안 도로(어두운 회색) 화소 — 사다리꼴 도로가 그려졌는지
    a1 = np.asarray(p1).astype(int)
    sub = a1[card_box[1]:card_box[3], card_box[0]:card_box[2], :]
    road_px = int(((np.abs(sub[..., 0] - 38) <= 6) & (np.abs(sub[..., 1] - 50) <= 6) & (np.abs(sub[..., 2] - 56) <= 6)).sum())
    assert road_px > 8000, f"① 분기 도로 사다리꼴 화소 부족 {road_px}"
    # 상단 배너 신호 문구(노란 글자)
    amber = int(((a1[..., 0] >= 230) & (a1[..., 1] >= 190) & (a1[..., 2] <= 100)).sum())
    assert amber > 600, f"① 신호 배너 글자 화소 부족 {amber}"

    portal_px = bright_in(p2, portal_box, min_g=150, max_r=100)
    assert portal_px > 2500, f"② 터널 포털 카드 화소 부족 {portal_px}"

    a3 = np.asarray(p3).astype(int)
    amber3 = int(((a3[..., 0] >= 230) & (a3[..., 1] >= 190) & (a3[..., 2] <= 100)).sum())
    assert amber3 > 500, f"③ 주의 배너 글자 화소 부족 {amber3}"

    # ④ 메인 — 모의주행 버튼 자리(초록 글자)가 그려졌고, 원본 메인과 달라졌다
    btn_px = bright_in(p4, btn_box, min_g=170, max_r=140)
    assert btn_px > 800, f"④ 모의주행 버튼 글자 화소 부족 {btn_px}"
    diff = int((np.abs(np.asarray(p4).astype(int)[btn_box[1]:btn_box[3], btn_box[0]:btn_box[2], :] -
                       np.asarray(main_before).astype(int)[btn_box[1]:btn_box[3], btn_box[0]:btn_box[2], :]).sum(axis=-1) > 30).sum())
    assert diff > 2000, f"④ 모의주행 버튼 교체 차이 화소 부족 {diff}"
    return lane_px, road_px, amber, portal_px, amber3, btn_px, diff


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_phone_v5_0_main.png"
    # ① 신호 배너 + 2.5D 분기 카드
    p1 = v46.render_nav("[▲ 진행 12s] 직진 · 참고용 · 실제 신호등 확인 필수", "우회전 — 만수사거리", "180m")
    p1, card_box = draw_lane_branch_card(p1, "만수사거리 우회전", "180m", ("S", "S", "R"), (2,), "right")

    # ② 터널 아치 포털
    p2 = v46.render_nav("원이시루 터널 진입 280m", "터널 진입", "280m")
    p2, portal_box = draw_tunnel_portal_card(p2, "원이시루 터널 진입")

    # ③ 급커브·사고다발 주의 배너
    p3 = v46.render_nav("⚠ 사고다발 구간 300m 전", "우회전 — 만수사거리", "180m")

    # ④ 메인 — 모의주행 버튼
    main_before = v245.render_main(stream_on=True, with_destination=True).convert("RGB")
    p4, btn_box = render_main_v50()

    lane_px, road_px, amber, portal_px, amber3, btn_px, diff = verify(
        p1, p2, p3, p4, card_box, portal_box, btn_box, main_before
    )
    panels = [
        (p1, "① v5.0 내비 — 신호등 배너 `[▲ 진행 12s] 직진 · 참고용 · 실제 신호등 확인 필수` + 2.5D 차선 분기 카드"),
        (p2, "② v5.0 내비 — 터널 아치 포털 그래픽 + `원이시루 터널 진입 280m`"),
        (p3, "③ v5.0 내비 — `⚠ 사고다발 구간 300m 전` 주의 배너"),
        (p4, "④ v5.0 메인 — `모의주행` 버튼 (명칭 통일)"),
    ]
    v38.save_sheet(panels, out) if hasattr(v38, "save_sheet") else None
    if not hasattr(v38, "save_sheet"):
        sheet = Image.new("RGB", (W * len(panels) + GAP * (len(panels) + 1), H + CAP + GAP * 2), BG)
        d = ImageDraw.Draw(sheet)
        for i, (p, cap) in enumerate(panels):
            x = GAP + i * (W + GAP)
            sheet.paste(p, (x, GAP))
            text(d, (x + 6, GAP + H + 18), cap, 24, (190, 196, 200), anchor="la")
        os.makedirs(os.path.dirname(out), exist_ok=True)
        sheet.save(out)
        print(f"saved {out} ({sheet.width}x{sheet.height})")
    print(f"pixel check OK — lane branch px {lane_px} (road {road_px}), signal banner amber {amber}, "
          f"tunnel portal px {portal_px}, caution banner amber {amber3}, main button px {btn_px} (diff {diff})")


if __name__ == "__main__":
    main()
