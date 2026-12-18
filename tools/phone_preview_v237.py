#!/usr/bin/env python3
"""
v3.7 폰 앱 예상화면 (1080x1920) — Balni 내비 대중교통 자동 승차 인식.

그리는 것:
  ① 길안내 시작 — 첫 승차 정류장 반경(45m+정확도 보정) 안이면 도보 안내 없이
     `시청앞 정류장에 도착했습니다. 72번 버스에 탑승하세요.` + 실시간 도착 `72번 · 3분 후 도착`
  ② 자동 승차 확인 — 정류장 대기 중 속도 상승 + 실시간 임박(`72번 · 잠시 후 도착`)
     → `72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.` (아이콘 bus, 대기 글 내림)
  ③ 버스 승차 중 — `🚏 현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 2정류장 남음`
     음성 `현재 남동구청 정류장, 하차할 구월사거리 정류장까지 2정류장 남았습니다.`

사용: python3 tools/phone_preview_v237.py screenshots/preview_phone_v3_7.png
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFont

FONT_B = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
FONT_R = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"
BG = (18, 18, 18)
CARD = (32, 34, 32)
GREEN = (0, 230, 118)
TXT = (235, 235, 235)
MUTED = (160, 170, 160)
BLUE = (110, 180, 255)


def font(size, bold=False):
    try:
        return ImageFont.truetype(FONT_B if bold else FONT_R, size)
    except Exception:
        return ImageFont.load_default()


def rr(draw, box, r, fill=None, outline=None, width=1):
    draw.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "/workspace/work/rokid-maps/screenshots/preview_phone_v3_7.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    W, H = 1080, 1920
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)

    # 상단 바
    d.text((40, 68), "Balni 내비", fill=TXT, font=font(46, True), anchor="lm")
    d.text((W - 36, 68), "대중교통 · 인천", fill=GREEN, font=font(30, True), anchor="rm")

    # 경로 요약 카드
    rr(d, (28, 120, W - 28, 330), 28, fill=CARD)
    d.text((56, 170), "경로", fill=GREEN, font=font(26, True), anchor="lm")
    d.text((56, 228), "도보 120m → 72번 버스(3정거장) → 1호선(2역)", fill=TXT, font=font(32, True), anchor="lm")
    d.text((56, 288), "총 1,500원 · 약 18분 · 20:56 도착 예정", fill=MUTED, font=font(28), anchor="lm")

    # ① 시작 단계 자동 판단 (이미 정류장 반경 안 → 도보 안내 생략)
    rr(d, (28, 360, W - 28, 720), 28, fill=(24, 42, 28))
    d.text((56, 410), "① 길안내 시작 — 정류장 반경 45m 안(정확도 보정)", fill=GREEN, font=font(28, True), anchor="lm")
    rr(d, (56, 450, 132, 526), 16, fill=(0, 80, 44))
    d.text((94, 488), "BUS", fill=GREEN, font=font(26, True), anchor="mm")
    d.text((150, 470), "시청앞 정류장에 도착했습니다.", fill=TXT, font=font(36, True), anchor="lm")
    d.text((150, 520), "72번 버스에 탑승하세요.", fill=TXT, font=font(36, True), anchor="lm")
    rr(d, (150, 560, 600, 624), 18, fill=(20, 64, 36))
    d.text((374, 592), "실시간 도착: 72번 · 3분 후 도착", fill=GREEN, font=font(28, True), anchor="mm")
    d.text((150, 668), "도보 안내(걷는 사람 아이콘) 없이 바로 승차 대기로 시작", fill=MUTED, font=font(26), anchor="lm")

    # ② 자동 승차 확인 (속도 상승 + 도착 임박)
    rr(d, (28, 750, W - 28, 1160), 28, fill=(24, 42, 28))
    d.text((56, 800), "② 자동 승차 확인 — 도보 초과 속도(≥3.3m/s 연속 2회) + 실시간 임박", fill=GREEN, font=font(28, True), anchor="lm")
    rr(d, (56, 840, 360, 916), 18, fill=(20, 64, 36))
    d.text((80, 878), "실시간 72번 · 잠시 후 도착", fill=GREEN, font=font(30, True), anchor="lm")
    rr(d, (380, 840, 660, 916), 18, fill=(20, 64, 36))
    d.text((404, 878), "속도 0 → 28 km/h", fill=BLUE, font=font(28, True), anchor="lm")
    rr(d, (56, 950, W - 56, 1054), 20, fill=(10, 30, 18), outline=GREEN, width=3)
    d.text((W // 2, 1002), "TTS  72번 버스에 탑승한 것으로 확인되어 안내를 시작합니다.", fill=GREEN, font=font(34, True), anchor="mm")
    d.text((56, 1104), "도보 대기 스텝이 남아 있어도 즉시 승차 스텝으로 전환 · 대기용 도착 글 내림", fill=MUTED, font=font(26), anchor="lm")

    # ③ 버스 승차 중 — 현재 정류장 + 하차할 정류장까지 남은 수
    rr(d, (28, 1190, W - 28, 1640), 28, fill=(24, 42, 28))
    d.text((56, 1240), "③ 버스 승차 중 — 현재 정류장 · 하차할 정류장 · 남은 정류장 수", fill=GREEN, font=font(28, True), anchor="lm")
    rr(d, (56, 1290, W - 56, 1380), 20, fill=(10, 30, 18))
    d.text((80, 1335), "현재 남동구청 정류장 · 하차할 구월사거리 정류장까지 2정류장 남음",
           fill=TXT, font=font(30, True), anchor="lm")
    # 안경 3분할 미리보기(작게)
    rr(d, (56, 1410, 300, 1600), 20, fill=(0, 0, 0), outline=(0, 120, 60), width=2)
    d.text((178, 1446), "남동구청 · 2정류장 남음", fill=GREEN, font=font(22, True), anchor="mm")
    d.text((178, 1500), "BUS 20:58  [ 3분할 ]", fill=(0, 200, 100), font=font(22), anchor="mm")
    d.text((178, 1560), "다음 구월사거리에서 내리세요", fill=(0, 160, 80), font=font(20), anchor="mm")
    d.text((330, 1450), "TTS  곧 만수동 정류장 지납니다.", fill=GREEN, font=font(27), anchor="lm")
    d.text((330, 1500), "하차할 구월사거리 정류장까지 2정류장 남았습니다.", fill=GREEN, font=font(25), anchor="lm")
    d.text((330, 1560), "TTS  현재 만수동 정류장, 1정류장 남았습니다.", fill=GREEN, font=font(25), anchor="lm")
    d.text((330, 1606), "다음 구월사거리 정류장에서 내리세요.", fill=GREEN, font=font(25), anchor="lm")

    # 하단 안내
    rr(d, (28, 1670, W - 28, 1860), 28, fill=CARD)
    d.text((56, 1714), "정류장/역 안내 문구 (v3.7)", fill=GREEN, font=font(28, True), anchor="lm")
    d.text((56, 1768), "곧 ○○정류장 지납니다. 하차할 △△정류장까지 3정류장 남았습니다.", fill=TXT, font=font(26), anchor="lm")
    d.text((56, 1816), "현재 ○○정류장, 1정류장 남았습니다. 다음 △△정류장에서 내리세요.", fill=TXT, font=font(26), anchor="lm")

    img.save(out)
    print(f"saved {out} ({W}x{H})")


if __name__ == "__main__":
    main()
