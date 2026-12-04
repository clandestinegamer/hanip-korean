"""Draw the launcher icons: 한 on 청 blue with a saekdong (rainbow-stripe) band."""
from PIL import Image, ImageDraw, ImageFont
import pathlib, sys
FONT = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"
BLUE = (28, 61, 143, 255)
STRIPES = [(210, 58, 43), (243, 181, 27), (43, 138, 87), (61, 107, 224), (232, 93, 154)]
res = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "android/app/src/main/res")

def glyph(img, cx, cy, size):
    d = ImageDraw.Draw(img)
    f = ImageFont.truetype(FONT, size, index=1)
    d.text((cx, cy), "한", font=f, fill=(255, 255, 255, 255), anchor="mm")

def stripes(img, x0, y0, w, h):
    d = ImageDraw.Draw(img)
    for i, c in enumerate(STRIPES):
        d.rectangle([x0 + w * i / 5, y0, x0 + w * (i + 1) / 5 - 1, y0 + h], fill=c + (255,))

def foreground(px):  # 108dp canvas, art inside the 66dp safe zone
    s = 4
    big = Image.new("RGBA", (px * s, px * s), (0, 0, 0, 0))
    u = px * s / 108
    glyph(big, 54 * u, 50 * u, int(40 * u))
    stripes(big, 33 * u, 72 * u, 42 * u, 4 * u)
    return big.resize((px, px), Image.LANCZOS)

def legacy(px):
    s = 4
    big = Image.new("RGBA", (px * s, px * s), (0, 0, 0, 0))
    W = px * s
    m = Image.new("L", (W, W), 0)
    ImageDraw.Draw(m).rounded_rectangle([W * .04, W * .04, W * .96, W * .96], radius=W * .22, fill=255)
    bg = Image.new("RGBA", (W, W), BLUE)
    big.paste(bg, (0, 0), m)
    glyph(big, W / 2, W * .45, int(W * .5))
    stripes(big, W * .2, W * .74, W * .6, W * .06)
    return big.resize((px, px), Image.LANCZOS)

for name, mult in {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}.items():
    d = res / f"mipmap-{name}"
    d.mkdir(parents=True, exist_ok=True)
    legacy(int(48 * mult)).save(d / "ic_launcher.png")
    foreground(int(108 * mult)).save(d / "ic_launcher_foreground.png")
# preview of the adaptive icon as a circle
fg = foreground(432)
pv = Image.new("RGBA", (432, 432), BLUE)
pv.alpha_composite(fg)
m = Image.new("L", (432, 432), 0); ImageDraw.Draw(m).ellipse([0, 0, 431, 431], fill=255)
out = Image.new("RGBA", (432, 432), (255, 255, 255, 0)); out.paste(pv, (0, 0), m)
out.save("/tmp/icon_preview.png")
print("icons written")
