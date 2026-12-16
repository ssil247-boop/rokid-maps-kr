#!/usr/bin/env python3
"""
v2.17 OutlineFilter 미리보기 도구 — 원본 OSM 타일 PNG → raw ARGB(.bin) 변환,
OutlineFilterTest 가 만든 out_*.bin → 사람이 볼 수 있는 PNG 렌더.

사용:
  python3 tools/outline_preview.py encode input.png            # input.bin 생성
  python3 tools/outline_preview.py render out_drive16_drive.bin # PNG 렌더(3배 확대)
"""
import sys
import struct
from PIL import Image


def encode(path: str) -> None:
    im = Image.open(path).convert("RGBA")
    w, h = im.size
    px = im.load()
    out = path[: path.rfind(".")] + ".bin"
    with open(out, "wb") as f:
        f.write(struct.pack(">ii", w, h))
        for y in range(h):
            for x in range(w):
                r, g, b, a = px[x, y]
                f.write(struct.pack(">I", (a << 24) | (r << 16) | (g << 8) | b))
    print(f"{out}: {w}x{h}")


def render(path: str) -> None:
    with open(path, "rb") as f:
        w, h = struct.unpack(">ii", f.read(8))
        data = f.read()
    im = Image.new("RGB", (w, h))
    px = im.load()
    for i in range(w * h):
        v = struct.unpack(">I", data[i * 4 : (i + 1) * 4])[0]
        a = (v >> 24) & 255
        px[i % w, i // w] = ((v >> 16) & 255, (v >> 8) & 255, v & 255) if a else (0, 0, 0)
    out = path[: path.rfind(".")] + ".png"
    im.resize((w * 3, h * 3), Image.NEAREST).save(out)
    print(f"{out}: {w}x{h} (x3)")


if __name__ == "__main__":
    if len(sys.argv) != 3 or sys.argv[1] not in ("encode", "render"):
        print(__doc__)
        sys.exit(1)
    {"encode": encode, "render": render}[sys.argv[1]](sys.argv[2])
