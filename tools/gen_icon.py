#!/usr/bin/env python3
"""Builds the VeloMusic launcher assets from the chosen simple icon (3 white minimal).

Adaptive foreground (108dp viewport), monochrome layer, and the legacy PNG mipmaps
(mdpi..xxxhdpi) are all derived from one geometry so every density matches.
"""
import os
from PIL import Image, ImageDraw

BG = (253, 252, 249)      # #FDFCF9 cream
DARK = (34, 37, 44)       # #22252C
PURPLE = (132, 101, 236)  # #8465EC

# Source measurements (1254px canvas)
SRC = [
    # x0, x1, y0, y1, colour
    (360, 488, 411, 810, DARK),
    (561, 687, 589, 939, PURPLE),
    (764, 893, 314, 812, DARK),
]
SRC_CX, SRC_CY = 626.5, 626.5
SRC_H = 626.0

RES = "app/src/main/res"


def bars(center_x, center_y, height, scale_ratio=1.0):
    """Bar rectangles in destination units, keeping the source proportions."""
    s = (height / SRC_H) * scale_ratio
    out = []
    for x0, x1, y0, y1, colour in SRC:
        out.append((
            center_x + (x0 - SRC_CX) * s,
            center_y + (y0 - SRC_CY) * s,
            center_x + (x1 - SRC_CX) * s,
            center_y + (y1 - SRC_CY) * s,
            colour,
        ))
    return out


def hex_colour(c):
    return "#%02X%02X%02X" % c


def vector(bars_list, path):
    parts = []
    for x0, y0, x1, y1, colour in bars_list:
        r = (x1 - x0) / 2.0
        d = (
            f"M{x0:.2f},{y0 + r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0 1 {r:.2f},-{r:.2f}"
            f"h{x1 - x0 - 2 * r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0 1 {r:.2f},{r:.2f}"
            f"v{y1 - y0 - 2 * r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0 1 -{r:.2f},{r:.2f}"
            f"h-{x1 - x0 - 2 * r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0 1 -{r:.2f},-{r:.2f}"
            "z"
        )
        parts.append(
            '    <path\n        android:pathData="%s"\n        android:fillColor="%s" />'
            % (d, hex_colour(colour))
        )
    body = "\n".join(parts)
    xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="108dp"\n'
        '    android:height="108dp"\n'
        '    android:viewportWidth="108"\n'
        '    android:viewportHeight="108">\n'
        f"{body}\n"
        "</vector>\n"
    )
    with open(path, "w") as f:
        f.write(xml)


def monochrome(bars_list, path):
    parts = []
    for x0, y0, x1, y1, _ in bars_list:
        r = (x1 - x0) / 2.0
        d = (
            f"M{x0:.2f},{y0 + r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0 1 {r:.2f},-{r:.2f}"
            f"h{x1 - x0 - 2 * r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0 1 {r:.2f},{r:.2f}"
            f"v{y1 - y0 - 2 * r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0 1 -{r:.2f},{r:.2f}"
            f"h-{x1 - x0 - 2 * r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0 1 -{r:.2f},-{r:.2f}"
            "z"
        )
        parts.append('    <path\n        android:pathData="%s"\n        android:fillColor="#FFFFFF" />' % d)
    body = "\n".join(parts)
    xml = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:width="108dp"\n'
        '    android:height="108dp"\n'
        '    android:viewportWidth="108"\n'
        '    android:viewportHeight="108">\n'
        f"{body}\n"
        "</vector>\n"
    )
    with open(path, "w") as f:
        f.write(xml)


def legacy(size, round_icon, path):
    """A launcher icon for API 25 and below: cream plate with the bars."""
    ss = 8
    w = size * ss
    img = Image.new("RGBA", (w, w), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    radius = w / 2 if round_icon else w * 0.215
    d.rounded_rectangle([0, 0, w - 1, w - 1], radius=radius, fill=BG + (255,))
    # The mark fills 64% of the plate, the same optical weight as the adaptive icon.
    for x0, y0, x1, y1, colour in bars(w / 2.0, w / 2.0, w * 0.64):
        r = (x1 - x0) / 2.0
        d.rounded_rectangle([x0, y0, x1, y1], radius=r, fill=colour + (255,))
    img.resize((size, size), Image.LANCZOS).save(path)


def main():
    fg = bars(54.0, 54.0, 46.0)
    vector(fg, os.path.join(RES, "drawable", "ic_launcher_foreground.xml"))
    monochrome(fg, os.path.join(RES, "drawable", "ic_launcher_monochrome.xml"))
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for name, px in sizes.items():
        folder = os.path.join(RES, f"mipmap-{name}")
        os.makedirs(folder, exist_ok=True)
        legacy(px, False, os.path.join(folder, "ic_launcher.png"))
        legacy(px, True, os.path.join(folder, "ic_launcher_round.png"))
    print("assets written")


if __name__ == "__main__":
    main()
