#!/usr/bin/env python3
"""Generate legacy launcher PNGs matching the adaptive icon vector."""
import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SIZES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}
SS = 8  # supersampling


def make_icon(px, round_icon=False):
    n = px * SS
    img = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    bg = (15, 42, 61, 255)
    if round_icon:
        d.ellipse((0, 0, n - 1, n - 1), fill=bg)
    else:
        r = int(n * 0.23)
        d.rounded_rectangle((0, 0, n - 1, n - 1), radius=r, fill=bg)

    cx = cy = n / 2
    ring_r = n * 0.285
    ring_w = max(2, int(n * 0.052))
    d.ellipse((cx - ring_r, cy - ring_r, cx + ring_r, cy + ring_r),
              outline=(74, 222, 128, 255), width=ring_w)

    hand_w = max(2, int(n * 0.050))
    d.line((cx, cy, cx, cy - n * 0.195), fill=(248, 250, 252, 255), width=hand_w)
    d.line((cx, cy, cx + n * 0.135, cy + n * 0.080), fill=(248, 250, 252, 255), width=hand_w)
    dot = n * 0.036
    d.ellipse((cx - dot, cy - dot, cx + dot, cy + dot), fill=(248, 250, 252, 255))

    return img.resize((px, px), Image.LANCZOS)


def main():
    for density, px in SIZES.items():
        folder = os.path.join(ROOT, "res", "mipmap-" + density)
        os.makedirs(folder, exist_ok=True)
        make_icon(px, False).save(os.path.join(folder, "ic_launcher.png"))
        make_icon(px, True).save(os.path.join(folder, "ic_launcher_round.png"))
        print(density, px)


if __name__ == "__main__":
    main()
