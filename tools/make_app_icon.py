"""Build the Android launcher icons from the campaign crest artwork.

Run:  python tools/make_app_icon.py
Writes res/mipmap-*/ic_launcher*.png plus the adaptive-icon XML.
"""

from __future__ import annotations

import pathlib

from PIL import Image, ImageDraw

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "data" / "icon" / "app-icon.webp"
RES = ROOT / "android" / "src" / "main" / "res"

LEGACY = [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)]
ADAPTIVE = [("mdpi", 108), ("hdpi", 162), ("xhdpi", 216), ("xxhdpi", 324), ("xxxhdpi", 432)]

# The gold frame sits inside the outer 7% of the artwork; cropping it lets the stone and
# crystal fill the adaptive icon's visible circle edge to edge.
CROP = 0.07
# Content fills 72 of the 108dp adaptive canvas, so the launcher mask never reveals a seam.
CONTENT = 0.72


def rounded_mask(size: int, radius_ratio: float) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    draw.rounded_rectangle((0, 0, size - 1, size - 1), radius=int(size * radius_ratio), fill=255)
    return mask


def circle_mask(size: int) -> Image.Image:
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    draw.ellipse((0, 0, size - 1, size - 1), fill=255)
    return mask


def main() -> int:
    art = Image.open(SRC).convert("RGBA")
    width, height = art.size

    for folder, size in LEGACY:
        target = RES / f"mipmap-{folder}"
        target.mkdir(parents=True, exist_ok=True)
        square = art.resize((size, size), Image.LANCZOS)
        for name, mask in (
            ("ic_launcher.png", rounded_mask(size, 0.22)),
            ("ic_launcher_round.png", circle_mask(size)),
        ):
            out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
            out.paste(square, (0, 0), mask)
            out.save(target / name, optimize=True)

    margin = int(round(width * CROP))
    inner = art.crop((margin, margin, width - margin, height - margin))

    for folder, size in ADAPTIVE:
        target = RES / f"mipmap-{folder}"
        target.mkdir(parents=True, exist_ok=True)
        canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        content = int(round(size * CONTENT))
        art_layer = inner.resize((content, content), Image.LANCZOS)
        offset = (size - content) // 2
        canvas.paste(art_layer, (offset, offset), art_layer)
        canvas.save(target / "ic_launcher_foreground.png", optimize=True)

    anydpi = RES / "mipmap-anydpi-v26"
    anydpi.mkdir(parents=True, exist_ok=True)
    adaptive = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@color/ic_launcher_background" />\n'
        '    <foreground android:drawable="@mipmap/ic_launcher_foreground" />\n'
        "</adaptive-icon>\n"
    )
    (anydpi / "ic_launcher.xml").write_text(adaptive, encoding="utf-8")
    (anydpi / "ic_launcher_round.xml").write_text(adaptive, encoding="utf-8")

    values = RES / "values"
    values.mkdir(parents=True, exist_ok=True)
    (values / "colors.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<resources>\n"
        '    <color name="ic_launcher_background">#0A0A0D</color>\n'
        "</resources>\n",
        encoding="utf-8",
    )

    print("wrote launcher icons to", RES)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
