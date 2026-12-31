"""Build Shirabe showcase posters from Likhon's screenshots.

Design: Claude design system (night-violet gradient, Figtree-style type,
phone frame + headline + subline). Raw screenshots are never published
as-is; every screen is edited into a 1080x1920 poster. Also patches
docs/index.html to use the posters and to carry the in-app Credits and
Terms & Conditions. Run from the repo root: python tools/make_posters.py
"""
import re, textwrap
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "docs/screenshots"
OUT = ROOT / "docs/posters"
OUT.mkdir(parents=True, exist_ok=True)

CAPTIONS = [
 ("Your song, centre stage", "Artwork, colour and controls that stay out of the way."),
 ("Know what's next", "Reorder, remove or keep the queue rolling."),
 ("Sing every line", "Synced lyrics, with a Banglish view for Bengali songs."),
 ("Go exploring", "New releases, charts, radio and artists in one place."),
 ("Find your mood and language", "Songs and playlists gathered by the music you love."),
 ("Turn the knobs", "Bass, clarity, warmth and room, tuned to your ears."),
 ("Good day, good music", "Pick up where you left off, in the theme you like."),
 ("Draw your own sound", "A 10-band equaliser with presets and saved sounds."),
 ("Change the whole mood", "Slowed, Nightcore, 8D, Vinyl and more."),
 ("No awkward gaps", "Crossfade, skip silence and keep the music going."),
 ("Free and open", "GPL-3.0 software with no ads and no account needed."),
 ("Dress it your way", "Themes, fonts, accent colours and frosted glass."),
 ("Choose how it plays", "Cover, record or orbit, plus a lock-screen player."),
]
TOP, BOT = (26, 18, 40), (58, 28, 92)          # deep plum -> violet
ACCENTS = [(58, 134, 255), (139, 92, 246), (255, 107, 203)]

def font(size, bold=True):
    names = ["DejaVuSans-Bold.ttf" if bold else "DejaVuSans.ttf"]
    for base in ("/usr/share/fonts/truetype/dejavu/", "/usr/share/fonts/"):
        for n in names:
            p = Path(base + n)
            if p.exists(): return ImageFont.truetype(str(p), size)
    return ImageFont.load_default()

def gradient(w, h, top=TOP, bot=BOT):
    img = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / max(h - 1, 1)
        d.line([(0, y), (w, y)], fill=tuple(int(top[i] + (bot[i]-top[i])*t) for i in range(3)))
    glow = Image.new("RGB", (w, h), (0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for i, c in enumerate(ACCENTS):
        x, y, r = int(w*(0.15+0.35*i)), int(h*(0.08+0.1*i)), int(w*0.42)
        gd.ellipse([x-r, y-r, x+r, y+r], fill=tuple(v//3 for v in c))
    glow = glow.filter(ImageFilter.GaussianBlur(180))
    return Image.blend(img, Image.blend(img, glow, 0.55), 0.8)

def phone(shot, width):
    """Crop Android status/nav bars, round corners, add a frame."""
    im = Image.open(shot).convert("RGB")
    w, h = im.size
    im = im.crop((0, int(h*0.052), w, int(h*0.955)))
    im = im.resize((width, int(width * im.height / im.width)), Image.LANCZOS)
    r = int(width * 0.09)
    mask = Image.new("L", im.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, im.width-1, im.height-1], r, fill=255)
    framed = Image.new("RGBA", (im.width+16, im.height+16), (0, 0, 0, 0))
    ImageDraw.Draw(framed).rounded_rectangle([0, 0, framed.width-1, framed.height-1], r+8, fill=(12, 10, 20, 255))
    framed.paste(im, (8, 8), mask)
    return framed

def paste_shadow(base, im, x, y):
    sh = Image.new("RGBA", base.size, (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle([x, y+18, x+im.width, y+im.height+18], 60, fill=(0, 0, 0, 160))
    base.alpha_composite(sh.filter(ImageFilter.GaussianBlur(28)))
    base.alpha_composite(im, (x, y))

def poster(i, head, sub):
    W, H = 1080, 1920
    img = gradient(W, H).convert("RGBA")
    d = ImageDraw.Draw(img)
    d.text((W//2, 92), "SHIRABE", font=font(40), fill=(255, 255, 255, 200), anchor="ma")
    y = 170
    for line in textwrap.wrap(head, 18):
        d.text((W//2, y), line, font=font(84), fill="white", anchor="ma"); y += 98
    y += 6
    for line in textwrap.wrap(sub, 38):
        d.text((W//2, y), line, font=font(42, False), fill=(232, 226, 248), anchor="ma"); y += 56
    ph = phone(SRC / f"shirabe-{i:02d}.jpg", 660)
    paste_shadow(img, ph, (W-ph.width)//2, max(y+36, 560))
    img.convert("RGB").save(OUT / f"poster-{i:02d}.jpg", quality=88)

def hero():
    W, H = 1600, 900
    img = gradient(W, H).convert("RGBA")
    d = ImageDraw.Draw(img)
    d.text((90, 210), "Shirabe", font=font(120), fill="white")
    d.text((94, 360), "Your melody, your way.", font=font(48), fill=(255, 214, 240))
    for j, line in enumerate(["Free, open-source Android", "music player. Online + offline,", "synced lyrics, downloads,", "studio sound. No ads."]):
        d.text((94, 470+j*52), line, font=font(40, False), fill=(232, 226, 248))
    for j, n in enumerate((3, 1, 6)):
        ph = phone(SRC / f"shirabe-{n:02d}.jpg", 250 if j != 1 else 285)
        paste_shadow(img, ph, 880 + j*215 - (15 if j == 1 else 0), 150 if j != 1 else 90)
    img.convert("RGB").save(OUT / "hero.jpg", quality=90)

CREDITS = ("Credits: Metrolist, Hibiki (GPL-3.0), One Wave (GPL-3.0), AutoEq (MIT). "
  "InnerTube request/response shapes adapted from InnerTubeX (GPL-3.0); "
  "download approach informed by yt-dlp (Unlicense).")
TERMS = [
 ("One library, with or without internet", "The songs already on your phone are the heart of Shirabe: they play happily with no connection at all. There is also an optional Online section (YouTube Music) for discovering more \u2014 that part needs internet, and it works signed-out; signing in is your choice, at your own risk, and may go against YouTube's Terms."),
 ("What is yours stays yours", "Shirabe reads the audio files that already live on your phone, purely so it can list them and play them back to you. Your songs, playlists, favourites and settings stay on this device. What leaves the phone is requests to the online services below, plus the anonymous statistics described in Settings."),
 ("Who Shirabe talks to", "Depending on the features you use, Shirabe contacts YouTube Music (search, streaming, downloads), JioSaavn and SponsorBlock, LRCLIB, Lyrics.ovh, MusicBrainz, Deezer, ListenBrainz, Radio Browser and GitHub (update checks), plus a small Cloudflare Worker for the anonymous statistics you can switch off in Settings."),
 ("The honest small print", "Shirabe is free software under the GPL-3.0 licence. It is provided as is, with no warranty; use it at your own risk. Music belongs to its owners \u2014 Shirabe hosts no music and claims no rights to it, so download only what you have the right to and respect copyright and each service's terms. Shirabe is not affiliated with YouTube or Google."),
]

def patch_website():
    p = ROOT / "docs/index.html"
    html = p.read_text(encoding="utf-8")
    html = re.sub(r"screenshots/shirabe-(\d\d)\.jpg", r"posters/poster-\1.jpg", html)
    html = html.replace("screenshots/library.png", "posters/poster-07.jpg")
    html = html.replace("screenshots/equalizer.png", "posters/poster-08.jpg")
    html = re.sub(r" Credits: Metrolist[^<]*", "", html)
    if (html := re.sub(r"<section id='terms'.*?</section>\s*<section id='credits'.*?</section>", "", html, flags=re.S)    ) is not None:
        cards = "".join(f"<article class='term-card'><h3>{t}</h3><p>{b}</p></article>" for t, b in TERMS)
        section = ("<section id='terms' class='terms wrap'><h2>Terms &amp; Conditions</h2>"
                   f"<div class='terms-grid'>{cards}</div></section>"
                   f"<section id='credits' class='credits wrap'><h2>Credits</h2><p>{CREDITS}</p>"
                   "<p>Shirabe is created and maintained by <a href='https://github.com/saha-likhon'>Rakesh Saha Likhon</a>.</p></section>")
        html = html.replace("</main>", section + "</main>", 1) if "</main>" in html else html.replace("<footer", section + "<footer", 1)
    if ".terms-grid" not in html:
        css = (".terms,.credits{max-width:1100px;margin:0 auto;padding:64px 24px}"
               ".terms-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(240px,1fr));gap:16px}"
               ".term-card{border:1px solid rgba(139,92,246,.35);border-radius:20px;padding:20px;background:rgba(139,92,246,.08)}"
               ".shot img,.gallery img{border-radius:24px;box-shadow:0 24px 60px rgba(26,18,40,.35)}")
        html = html.replace("</style>", css + "</style>", 1)
    p.write_text(html, encoding="utf-8")

if __name__ == "__main__":
    for i, (h, s) in enumerate(CAPTIONS, 1): poster(i, h, s)
    hero(); patch_website()
    print("posters + hero built, website patched")
