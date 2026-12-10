"""Generate the Chrome extension icons (16/48/128 px) without external assets.

Usage: python scripts/generate-icons.py
Requires Pillow (already available in the development environment).
"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "chrome-extension" / "icons"
OUT.mkdir(parents=True, exist_ok=True)

SIZE = 512
BG_TOP = (124, 108, 255)
BG_BOTTOM = (58, 44, 160)
WHITE = (255, 255, 255)


def vertical_gradient(size: int) -> Image.Image:
    image = Image.new("RGB", (size, size), BG_TOP)
    draw = ImageDraw.Draw(image)
    for y in range(size):
        ratio = y / max(1, size - 1)
        color = tuple(round(BG_TOP[i] + (BG_BOTTOM[i] - BG_TOP[i]) * ratio) for i in range(3))
        draw.line((0, y, size, y), fill=color)
    return image


def load_font(size: int) -> ImageFont.FreeTypeFont:
    candidates = [
        Path(r"C:\Windows\Fonts\tahoma.ttf"),
        Path(r"C:\Windows\Fonts\segoeui.ttf"),
        Path(r"C:\Windows\Fonts\arial.ttf"),
        Path("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"),
        Path("/System/Library/Fonts/Supplemental/Arial Unicode.ttf"),
    ]
    for candidate in candidates:
        if candidate.is_file():
            try:
                return ImageFont.truetype(str(candidate), size)
            except OSError:
                continue
    return ImageFont.load_default()


def build() -> Image.Image:
    base = vertical_gradient(SIZE).convert("RGBA")

    # Soft highlight in the upper-left corner.
    glow = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    glow_draw = ImageDraw.Draw(glow)
    glow_draw.ellipse((-SIZE // 3, -SIZE // 2, SIZE // 2, SIZE // 2), fill=(255, 255, 255, 34))
    base = Image.alpha_composite(base, glow)

    # Rounded mask so the icon looks native in the toolbar.
    mask = Image.new("L", (SIZE, SIZE), 0)
    ImageDraw.Draw(mask).rounded_rectangle((12, 12, SIZE - 12, SIZE - 12), radius=112, fill=255)
    rounded = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    rounded.paste(base, (0, 0), mask)

    draw = ImageDraw.Draw(rounded)
    font = load_font(int(SIZE * 0.58))
    text = "د"
    bbox = draw.textbbox((0, 0), text, font=font)
    width = bbox[2] - bbox[0]
    height = bbox[3] - bbox[1]
    draw.text(
        ((SIZE - width) / 2 - bbox[0], (SIZE - height) / 2 - bbox[1] - SIZE * 0.02),
        text,
        font=font,
        fill=WHITE,
    )
    # Small accent dot to echo the "translator" badge.
    dot_radius = SIZE * 0.055
    cx, cy = SIZE * 0.76, SIZE * 0.76
    draw.ellipse((cx - dot_radius, cy - dot_radius, cx + dot_radius, cy + dot_radius), fill=(34, 195, 166, 255))
    return rounded


def main() -> None:
    master = build()
    for size in (16, 48, 128):
        master.resize((size, size), Image.LANCZOS).save(OUT / f"icon{size}.png")
    master.resize((256, 256), Image.LANCZOS).save(OUT / "icon256.png")
    print(f"Generated icons in {OUT}")


if __name__ == "__main__":
    main()
