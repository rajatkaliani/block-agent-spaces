#!/usr/bin/env python3
"""Draws every texture, model, icon and sound shipped with Block Agent Spaces.

All art is generated here from scratch so it can be changed in one place and stays in one style:
night-blue stone, brass trim, cream figures, and one shape per agent state.

    python3 tools/art/make_art.py          # rewrites src/main/resources/assets/...

Needs Pillow; sounds also need ffmpeg (skipped with a note when it is missing).
"""
import json
import math
import os
import random
import shutil
import subprocess
import sys

from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import palette as P  # noqa: E402

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
MOD = "block_agent_spaces"
ASSETS = os.path.join(ROOT, "src", "main", "resources", "assets", MOD)
VANILLA_FONT = os.path.join(ROOT, "src", "main", "resources", "assets", "minecraft", "font")


def write_json(path, value):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as out:
        json.dump(value, out, indent=1, sort_keys=True)
        out.write("\n")


def save(image, *parts):
    path = os.path.join(ASSETS, *parts)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    image.save(path)


def shade(colour, amount):
    return tuple(max(0, min(255, int(channel * amount))) for channel in colour)


def mix(a, b, t):
    return tuple(int(a[i] * (1 - t) + b[i] * t) for i in range(3))


# ---------------------------------------------------------------- state icons (8x8, one shape per state)

ICONS = {
    # name: (private-use character, eight rows; '#' is ink)
    "idle": ("\uE000", ["........", "..####..", ".#....#.", ".#....#.", ".#....#.", ".#....#.", "..####..", "........"]),
    "working": ("\uE001", ["........", ".####...", ".#####..", ".####...", "...##...", "....##..", ".....##.", "......#."]),
    "blocked": ("\uE002", ["...##...", "..####..", "..####..", "..####..", "...##...", "........", "...##...", "...##..."]),
    "reviewing": ("\uE003", ["..###...", ".#...#..", ".#...#..", ".#...#..", "..###...", ".....#..", "......#.", ".......#"]),
    "complete": ("\uE004", ["........", ".......#", "......##", ".....##.", "#...##..", "##.##...", ".###....", "..#....."]),
    "unknown": ("\uE005", ["..####..", ".#....#.", "......#.", "....##..", "...#....", "........", "...#....", "........"]),
    "question": ("\uE006", [".######.", "#......#", "#.#..#.#", "#......#", "#......#", ".##.###.", ".#.#....", ".##....."]),
    "failed": ("\uE007", ["........", "##....##", ".##..##.", "..####..", "..####..", ".##..##.", "##....##", "........"]),
    "star": ("\uE008", ["...#....", "...#....", "..###...", "#######.", "..###...", "...#....", "...#....", "........"]),
    "link": ("\uE009", ["........", ".##.....", "#..#....", "#..####.", ".##.#..#", "....#..#", ".....##.", "........"]),
    "offline": ("\uE00A", ["#.......", ".#.###..", "..#...#.", ".#.#..#.", ".#..#.#.", ".#...#..", "..###.#.", ".......#"]),
    "ticket": ("\uE00B", ["........", "#######.", "#.....#.", "..###.#.", "..###.#.", "#.....#.", "#######.", "........"]),
    "file": ("\uE00C", ["#####...", "#...##..", "#....#..", "#.##.#..", "#....#..", "#.##.#..", "#....#..", "######.."]),
    "review": ("\uE00D", ["........", ".######.", "#......#", "#.####.#", "#......#", "#.##...#", ".######.", "........"]),
    "key": ("\uE00E", ["........", ".######.", "#......#", "#......#", "#......#", "#......#", ".######.", "........"]),
    "arrow": ("\uE00F", ["........", "....#...", "....##..", "#######.", "#######.", "....##..", "....#...", "........"]),
}


def icon_sheet():
    names = list(ICONS)
    sheet = Image.new("RGBA", (8 * 16, 8), (0, 0, 0, 0))
    for index, name in enumerate(names):
        for y, row in enumerate(ICONS[name][1]):
            for x, cell in enumerate(row):
                if cell == "#":
                    sheet.putpixel((index * 8 + x, y), (255, 255, 255, 255))
    save(sheet, "textures", "font", "icons.png")
    # Added to the default font, so the icons work in any text without touching a vanilla glyph.
    write_json(os.path.join(VANILLA_FONT, "default.json"), {"providers": [{
        "type": "bitmap", "file": MOD + ":font/icons.png", "ascent": 7, "height": 8,
        "chars": ["".join(ICONS[name][0] for name in names)]}]})


# ---------------------------------------------------------------- the interface: smooth icons, shapes and type

def _stroke(draw, points, width, k):
    """A round-capped, round-joined line through points given on the 16-unit grid."""
    scaled = [(x * k, y * k) for x, y in points]
    draw.line(scaled, fill=255, width=int(width * k), joint="curve")
    r = width * k / 2
    for x, y in (scaled[0], scaled[-1]):
        draw.ellipse([x - r, y - r, x + r, y + r], fill=255)


def _ring(draw, cx, cy, radius, width, k, start=0, end=360):
    box = [(cx - radius) * k, (cy - radius) * k, (cx + radius) * k, (cy + radius) * k]
    draw.arc(box, start, end, fill=255, width=int(width * k))


def smooth_icon(name, k=8):
    """The same sixteen shapes as the pixel icons, drawn as smooth strokes for the interface's own font."""
    image = Image.new("L", (16 * k, 16 * k), 0)
    d = ImageDraw.Draw(image)
    w = 1.9
    if name == "idle":
        _ring(d, 8, 8.5, 5, w, k)
    elif name == "working":
        _stroke(d, [(12.5, 14), (7, 8.5)], 2.2, k)
        d.polygon([(x * k, y * k) for x, y in ((2.2, 6.4), (6.4, 2.2), (10.6, 6.4), (6.4, 10.6))], fill=255)
    elif name == "blocked":
        _stroke(d, [(8, 2.8), (8, 9.2)], 2.8, k)
        d.ellipse([6.4 * k, 12 * k, 9.6 * k, 15.2 * k], fill=255)
    elif name == "reviewing":
        _ring(d, 6.8, 6.8, 4.3, w, k)
        _stroke(d, [(10.2, 10.2), (14, 14)], 2.2, k)
    elif name == "complete":
        _stroke(d, [(2.6, 9), (6.4, 12.8), (13.6, 4.4)], 2.3, k)
    elif name == "unknown":
        _ring(d, 8, 5.8, 3.4, w, k, 180, 90)
        _stroke(d, [(8, 9.2), (8, 10.4)], w, k)
        d.ellipse([6.7 * k, 12.6 * k, 9.3 * k, 15.2 * k], fill=255)
    elif name == "question":
        d.rounded_rectangle([1.6 * k, 2.2 * k, 14.4 * k, 11.4 * k], radius=3 * k, outline=255, width=int(w * k))
        d.polygon([(x * k, y * k) for x, y in ((4, 10.6), (4, 14.8), (8.2, 10.6))], fill=255)
        for x in (5.4, 8, 10.6):
            d.ellipse([(x - 0.9) * k, 5.9 * k, (x + 0.9) * k, 7.7 * k], fill=255)
    elif name == "failed":
        _stroke(d, [(3.4, 3.9), (12.6, 13.1)], 2.3, k)
        _stroke(d, [(12.6, 3.9), (3.4, 13.1)], 2.3, k)
    elif name == "star":
        d.polygon([(x * k, y * k) for x, y in ((8, 1.5), (9.7, 6.8), (15, 8.5), (9.7, 10.2), (8, 15.5), (6.3, 10.2), (1, 8.5), (6.3, 6.8))], fill=255)
    elif name == "link":
        _ring(d, 5.6, 6.2, 3.4, w, k)
        _ring(d, 10.4, 10.8, 3.4, w, k)
        _stroke(d, [(6.8, 7.4), (9.2, 9.6)], w, k)
    elif name == "offline":
        _ring(d, 8, 8.5, 5.2, w, k)
        _stroke(d, [(3, 3.5), (13, 13.5)], w, k)
    elif name == "ticket":
        d.rounded_rectangle([1.6 * k, 4 * k, 14.4 * k, 13 * k], radius=2.2 * k, outline=255, width=int(w * k))
        _stroke(d, [(5, 8.5), (11, 8.5)], w, k)
    elif name == "file":
        d.polygon([(x * k, y * k) for x, y in ((3.4, 1.8), (9.4, 1.8), (12.8, 5.2), (12.8, 15), (3.4, 15))], outline=255, width=int(w * k))
        _stroke(d, [(5.8, 8.2), (10.4, 8.2)], 1.5, k)
        _stroke(d, [(5.8, 11.4), (10.4, 11.4)], 1.5, k)
    elif name == "review":
        d.rounded_rectangle([1.8 * k, 2.6 * k, 14.2 * k, 14.2 * k], radius=2.4 * k, outline=255, width=int(w * k))
        _stroke(d, [(4.8, 8.6), (7.2, 11), (11.4, 6)], 1.9, k)
    elif name == "key":
        d.rounded_rectangle([2 * k, 2.6 * k, 14 * k, 14.4 * k], radius=2.6 * k, outline=255, width=int(w * k))
    elif name == "arrow":
        _stroke(d, [(2.4, 8.5), (13, 8.5)], 2.1, k)
        _stroke(d, [(8.8, 4.2), (13.2, 8.5), (8.8, 12.8)], 2.1, k)
    return image.resize((16, 16), Image.LANCZOS)


def rounded(size, radius, k=8, outline=0):
    """A white rounded square with soft edges; `outline` > 0 leaves only a ring that thick."""
    mask = Image.new("L", (size * k, size * k), 0)
    d = ImageDraw.Draw(mask)
    if outline:
        d.rounded_rectangle([0, 0, size * k - 1, size * k - 1], radius=radius * k, outline=255, width=outline * k)
    else:
        d.rounded_rectangle([0, 0, size * k - 1, size * k - 1], radius=radius * k, fill=255)
    return mask.resize((size, size), Image.LANCZOS)


def ui_assets():
    """
    Shapes for the interface, drawn once per GUI scale so that a corner is rounded at the screen's own
    pixels however large the player sets the interface. Each is a nine-slice sprite tinted when drawn.
    """
    from PIL import ImageFilter
    sprites = os.path.join(ASSETS, "textures", "gui", "sprites", "ui")
    os.makedirs(sprites, exist_ok=True)

    def sprite(name, alpha, border, colour=(255, 255, 255)):
        image = Image.new("RGBA", alpha.size, colour + (0,))
        image.putalpha(alpha)
        image.save(os.path.join(sprites, name + ".png"))
        write_json(os.path.join(sprites, name + ".png.mcmeta"),
                   {"gui": {"scaling": {"type": "nine_slice", "width": alpha.size[0], "height": alpha.size[1], "border": border}}})

    for scale in (1, 2, 3, 4):
        for name, radius in (("panel", 5), ("chip", 3)):
            r = radius * scale
            sprite(f"{name}_{scale}", rounded(2 * r + 4, r), r + 1)
            sprite(f"{name}_ring_{scale}", rounded(2 * r + 4, r, outline=scale), r + 1)
        # A soft shadow: a dark rounded shape blurred outward, drawn a margin larger than its panel.
        margin, r = 12 * scale, 5 * scale
        size = 2 * (margin + r) + 4
        base = Image.new("L", (size, size), 0)
        ImageDraw.Draw(base).rounded_rectangle([margin, margin + 2 * scale, size - margin - 1, size - margin - 1 + 2 * scale], radius=r, fill=150)
        sprite(f"shadow_{scale}", base.filter(ImageFilter.GaussianBlur(5 * scale)), margin + r + 1, colour=(0, 0, 0))

    # Marks for the drawn graph: stars, their glow, rings, diamonds and the thread between them. They are drawn much
    # smaller than they are stored, so each has a wide soft edge; that is what keeps a slanted line or a small star smooth.
    def mark(name, alpha_at, size=48):
        image = Image.new("L", (size, size), 0)
        px = image.load()
        half = (size - 1) / 2
        for yy in range(size):
            for xx in range(size):
                px[xx, yy] = int(255 * max(0.0, min(1.0, alpha_at((xx - half) / half, (yy - half) / half))))
        out = Image.new("RGBA", (size, size), (255, 255, 255, 0))
        out.putalpha(image)
        out.save(os.path.join(sprites, name + ".png"))

    def soft(distance, radius, edge):
        return (radius - distance) / edge

    mark("star", lambda x, y: soft(math.hypot(x, y), 0.92, 0.42))
    mark("glow", lambda x, y: 0.55 * max(0.0, 1.0 - math.hypot(x, y)) ** 2)
    mark("ring", lambda x, y: min(soft(math.hypot(x, y), 0.94, 0.26), soft(-math.hypot(x, y), -0.5, 0.26)))
    mark("diamond", lambda x, y: soft(abs(x) + abs(y), 0.94, 0.42))
    mark("thread", lambda x, y: 1.0 - abs(y) ** 1.5, size=16)

    # Icons for the interface's own font: twice the pixel icons' size and smooth.
    names = list(ICONS)
    sheet = Image.new("RGBA", (16 * len(names), 16), (255, 255, 255, 0))
    for index, name in enumerate(names):
        glyph = Image.new("RGBA", (16, 16), (255, 255, 255, 0))
        glyph.putalpha(smooth_icon(name))
        sheet.paste(glyph, (index * 16, 0))
    save(sheet, "textures", "font", "icons_smooth.png")
    font = os.path.join(ASSETS, "font")
    os.makedirs(font, exist_ok=True)
    source = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fonts", "Inter-Medium.ttf")
    shutil.copyfile(source, os.path.join(font, "inter_medium.ttf"))
    shutil.copyfile(os.path.join(os.path.dirname(source), "OFL.txt"), os.path.join(font, "inter_medium.OFL.txt"))
    # The interface's font: Inter for letters, our smooth icons, then the game's own font for anything else.
    write_json(os.path.join(font, "ui.json"), {"providers": [
        {"type": "bitmap", "file": MOD + ":font/icons_smooth.png", "ascent": 7, "height": 8, "chars": ["".join(ICONS[name][0] for name in names)]},
        {"type": "ttf", "file": MOD + ":inter_medium.ttf", "size": 9.5, "oversample": 4.0, "shift": [0.0, 0.5], "skip": ""},
        {"type": "reference", "id": "minecraft:default"},
    ]})


def stamp(image, name, left, top, colour, scale=1):
    for y, row in enumerate(ICONS[name][1]):
        for x, cell in enumerate(row):
            if cell == "#":
                for dy in range(scale):
                    for dx in range(scale):
                        image.putpixel((left + x * scale + dx, top + y * scale + dy), colour + (255,))


# ---------------------------------------------------------------- block textures (16x16)

def speckle(base, seed, spread=0.06, size=16):
    rng = random.Random(seed)
    image = Image.new("RGBA", (size, size))
    for y in range(size):
        for x in range(size):
            image.putpixel((x, y), shade(base, 1 + rng.uniform(-spread, spread)) + (255,))
    return image


def tex_deck(stars=()):
    """A night-slate floor tile. Variants carry a few faint stars so a wide deck never reads as one stamp."""
    image = speckle(P.NIGHT_LIGHT, 1 + len(stars) * 7, 0.04)
    seam, lift = mix(P.NIGHT_LIGHT, P.NIGHT_EDGE, 0.75), shade(P.NIGHT_LIGHT, 1.12)
    for i in range(16):
        image.putpixel((i, 0), seam + (255,))
        image.putpixel((0, i), seam + (255,))
    for i in range(1, 16):
        image.putpixel((i, 1), lift + (255,))
        image.putpixel((1, i), lift + (255,))
    for x, y, strength in stars:
        image.putpixel((x, y), mix(P.NIGHT_LIGHT, P.STARLIGHT, strength) + (255,))
        if strength > 0.6:
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                image.putpixel((x + dx, y + dy), mix(P.NIGHT_LIGHT, P.STARLIGHT, 0.18) + (255,))
    return image


# name: (stars as x, y, brightness; how often it is chosen)
DECK_VARIANTS = {
    "deck": ((), 10),
    "deck_star_a": (((10, 6, 0.8),), 2),
    "deck_star_b": (((5, 11, 0.4), (12, 4, 0.3)), 3),
    "deck_star_c": (((4, 5, 0.5), (8, 8, 0.75), (12, 12, 0.35)), 1),
}


def tex_deck_inlay():
    image = tex_deck()
    draw = ImageDraw.Draw(image)
    draw.rectangle([3, 3, 12, 12], outline=P.BRASS_DARK + (255,))
    draw.rectangle([4, 4, 11, 11], outline=P.BRASS + (255,))
    for x, y in ((4, 4), (11, 4), (4, 11), (11, 11)):
        image.putpixel((x, y), P.BRASS_LIGHT + (255,))
    return image


def tex_wall():
    image = speckle(P.NIGHT, 2, 0.07)
    draw = ImageDraw.Draw(image)
    for row in range(4):
        y = row * 4
        draw.line([(0, y + 3), (15, y + 3)], fill=P.NIGHT_EDGE + (255,))
        offset = 0 if row % 2 == 0 else 4
        for x in range(offset, 16, 8):
            draw.line([(x, y), (x, y + 2)], fill=P.NIGHT_EDGE + (255,))
        draw.line([(0, y), (15, y)], fill=shade(P.NIGHT_LIGHT, 1.05) + (255,))
    return image


def tex_brass():
    """A polished plate: a diagonal sheen, a bevelled edge and four rivets, so it reads as metal and not planks."""
    image = Image.new("RGBA", (16, 16))
    rng = random.Random(3)
    for y in range(16):
        for x in range(16):
            sheen = max(0.0, 1 - abs((x + y) - 12) / 5.0) * 0.16
            image.putpixel((x, y), shade(P.BRASS, 0.93 + sheen + rng.uniform(-0.025, 0.025)) + (255,))
    draw = ImageDraw.Draw(image)
    draw.rectangle([0, 0, 15, 15], outline=P.BRASS_DARK + (255,))
    draw.line([(1, 1), (14, 1)], fill=P.BRASS_LIGHT + (255,))
    draw.line([(1, 1), (1, 14)], fill=P.BRASS_LIGHT + (255,))
    draw.line([(2, 14), (14, 14)], fill=shade(P.BRASS, 0.78) + (255,))
    draw.line([(14, 2), (14, 14)], fill=shade(P.BRASS, 0.78) + (255,))
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        image.putpixel((x, y), P.BRASS_DARK + (255,))
        image.putpixel((x, y - 1), P.BRASS_LIGHT + (255,))
    return image


def tex_plinth_top():
    image = speckle(P.SLATE, 4, 0.05)
    draw = ImageDraw.Draw(image)
    draw.rectangle([0, 0, 15, 15], outline=P.BRASS_DARK + (255,))
    draw.ellipse([3, 3, 12, 12], outline=P.BRASS + (255,))
    return image


def tex_plinth_side():
    image = speckle(P.SLATE, 5, 0.05)
    draw = ImageDraw.Draw(image)
    draw.line([(0, 0), (15, 0)], fill=P.BRASS + (255,))
    draw.line([(0, 1), (15, 1)], fill=P.BRASS_DARK + (255,))
    draw.line([(0, 15), (15, 15)], fill=P.NIGHT_EDGE + (255,))
    for x in (3, 8, 13):
        draw.line([(x, 4), (x, 12)], fill=shade(P.SLATE, 0.8) + (255,))
    return image


def tex_board():
    image = speckle(shade(P.NIGHT, 0.9), 6, 0.04)
    draw = ImageDraw.Draw(image)
    draw.rectangle([0, 0, 15, 15], outline=P.BRASS_DARK + (255,))
    return image


def tex_lamp(glow, icon, lit=True, level=1.0):
    """A caged lantern whose face carries the state's shape, so it reads without the colour."""
    core = shade(glow, level) if lit else shade(P.STONE_DARK, 0.7)
    image = Image.new("RGBA", (16, 16), core + (255,))
    for y in range(16):
        for x in range(16):
            distance = max(abs(x - 7.5), abs(y - 7.5)) / 7.5
            image.putpixel((x, y), mix(mix(core, P.WHITE, 0.35 if lit else 0), core, distance) + (255,))
    draw = ImageDraw.Draw(image)
    draw.rectangle([0, 0, 15, 15], outline=P.INK + (255,))
    draw.rectangle([1, 1, 14, 14], outline=P.BRASS_DARK + (255,))
    stamp(image, icon, 4, 4, P.INK if lit else P.STONE)
    return image


# How a lamp moves says what its agent is doing, a second cue beside shape and colour:
# working breathes, blocked blinks hard, everything else holds still.
LAMP_MOTION = {
    # block name: (brightness of each frame, ticks per frame, blend between frames)
    "lamp_working": ([1.0, 0.9, 0.78, 0.9], 10, True),
    "lamp_blocked": ([1.0, 0.45], 9, False),
}


def lamp_strip(name, glow, icon, lit):
    """The lamp's texture: one frame, or a vertical strip of frames with its animation file."""
    levels, ticks, blend = LAMP_MOTION.get(name, ([1.0], 0, False))
    strip = Image.new("RGBA", (16, 16 * len(levels)))
    for index, level in enumerate(levels):
        strip.paste(tex_lamp(glow, icon, lit, level), (0, 16 * index))
    meta = os.path.join(ASSETS, "textures", "block", name + ".png.mcmeta")
    if len(levels) > 1:
        write_json(meta, {"animation": {"frametime": ticks, "interpolate": blend}})
    elif os.path.exists(meta):
        os.remove(meta)
    return strip


def glowing_cube(textures, emission):
    """A full cube whose faces never render darker than `emission`, so a lit lamp reads at night."""
    faces = {side: {"uv": [0, 0, 16, 16], "texture": "#side" if side not in ("up", "down") else "#" + ("top" if side == "up" else "bottom"), "cullface": side}
             for side in ("north", "south", "east", "west", "up", "down")}
    element = {"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces}
    if emission > 0:
        element["light_emission"] = emission
        element["shade"] = False
    return {"parent": "minecraft:block/block", "textures": dict(textures, particle=textures["side"]), "elements": [element]}


LAMPS = {
    # block name: (glow colour, icon, light level)
    "lamp_idle": (P.STONE, "idle", 3),
    "lamp_working": (P.AMBER, "working", 12),
    "lamp_blocked": (P.ALERT, "blocked", 15),
    "lamp_reviewing": (P.VIOLET, "reviewing", 10),
    "lamp_complete": (P.GREEN, "complete", 8),
    "lamp_unknown": (P.STONE_DARK, "unknown", 0),
}

CUBES = {
    "deck": tex_deck, "deck_inlay": tex_deck_inlay, "wall": tex_wall, "brass": tex_brass, "board": tex_board,
}


def blocks():
    for name, draw in CUBES.items():
        save(draw(), "textures", "block", name + ".png")
        write_json(os.path.join(ASSETS, "models", "block", name + ".json"),
                   {"parent": "minecraft:block/cube_all", "textures": {"all": f"{MOD}:block/{name}"}})
    save(tex_plinth_top(), "textures", "block", "plinth_top.png")
    save(tex_plinth_side(), "textures", "block", "plinth_side.png")
    write_json(os.path.join(ASSETS, "models", "block", "plinth.json"),
               {"parent": "minecraft:block/cube_bottom_top",
                "textures": {"top": f"{MOD}:block/plinth_top", "bottom": f"{MOD}:block/deck", "side": f"{MOD}:block/plinth_side"}})
    for name, (glow, icon, light) in LAMPS.items():
        save(lamp_strip(name, glow, icon, light > 0), "textures", "block", name + ".png")
        write_json(os.path.join(ASSETS, "models", "block", name + ".json"),
                   glowing_cube({"top": f"{MOD}:block/brass", "bottom": f"{MOD}:block/brass", "side": f"{MOD}:block/{name}"}, 15 if light >= 8 else light))
    for name in list(CUBES) + ["plinth"] + list(LAMPS):
        write_json(os.path.join(ASSETS, "blockstates", name + ".json"), {"variants": {"": {"model": f"{MOD}:block/{name}"}}})
        write_json(os.path.join(ASSETS, "items", name + ".json"), {"model": {"type": "minecraft:model", "model": f"{MOD}:block/{name}"}})
    # The deck picks among its variants by position, the way vanilla varies grass and stone.
    for name, (stars, weight) in DECK_VARIANTS.items():
        save(tex_deck(stars), "textures", "block", name + ".png")
        write_json(os.path.join(ASSETS, "models", "block", name + ".json"),
                   {"parent": "minecraft:block/cube_all", "textures": {"all": f"{MOD}:block/{name}"}})
    write_json(os.path.join(ASSETS, "blockstates", "deck.json"),
               {"variants": {"": [{"model": f"{MOD}:block/{name}", "weight": weight} for name, (_, weight) in DECK_VARIANTS.items()]}})


# ---------------------------------------------------------------- figures and props (cuboid models)

SWATCH = {name: index for index, (name, _) in enumerate(P.SWATCHES)}


def swatch_sheet():
    image = Image.new("RGBA", (16, 16))
    rng = random.Random(9)
    for index, (_, colour) in enumerate(P.SWATCHES):
        for y in range(4):
            for x in range(4):
                image.putpixel((index % 4 * 4 + x, index // 4 * 4 + y), shade(colour, 1 + rng.uniform(-0.04, 0.04)) + (255,))
    save(image, "textures", "item", "swatches.png")


class Model:
    """Collects boxes; every face samples one flat swatch. `stone` turns the whole thing to statue grey."""

    def __init__(self, stone=False):
        self.elements = []
        self.stone = stone

    def box(self, x0, y0, z0, x1, y1, z1, colour, tint=False, rotation=None, glow=False):
        if self.stone:
            colour, tint, glow = ("ink" if colour == "ink" else "stone"), False, False
        index = SWATCH[colour]
        u, v = index % 4 * 4, index // 4 * 4
        face = {"uv": [u + 0.5, v + 0.5, u + 3.5, v + 3.5], "texture": "#s"}
        if tint:
            face["tintindex"] = 0
        element = {"from": [x0, y0, z0], "to": [x1, y1, z1],
                   "faces": {side: dict(face) for side in ("north", "south", "east", "west", "up", "down")}}
        if rotation:
            element["rotation"] = rotation
        if glow:
            # Glowing parts keep their full colour in the dark while the body takes the room's light.
            element["light_emission"] = 15
            element["shade"] = False
        self.elements.append(element)
        return self

    def write(self, *name):
        write_json(os.path.join(ASSETS, "models", "item", *name[:-1], name[-1] + ".json"),
                   {"textures": {"s": f"{MOD}:item/swatches", "particle": f"{MOD}:item/swatches"}, "elements": self.elements})
        write_json(os.path.join(ASSETS, "items", *name[:-1], name[-1] + ".json"),
                   {"model": {"type": "minecraft:model", "model": f"{MOD}:item/" + "/".join(name),
                              "tints": [{"type": "minecraft:custom_model_data", "index": 0, "default": 0xF4F4F4}]}})


KINDS = ["horns", "kiln", "lamp", "fin", "crate", "dome"]
POSES = ["idle", "working_a", "working_b", "blocked_a", "blocked_b", "reviewing", "complete", "unknown"]
LANTERN = {"idle": "steel", "working": "amber", "blocked": "alert", "reviewing": "violet", "complete": "green", "unknown": "stone"}


def head(m, kind, hy):
    m.box(4.5, hy, 4.5, 11.5, hy + 7, 11.5, "cream")
    m.box(5.7, hy + 3, 4.2, 6.9, hy + 4.6, 4.6, "ink")
    m.box(9.1, hy + 3, 4.2, 10.3, hy + 4.6, 4.6, "ink")
    top = hy + 7
    if kind == "horns":
        m.box(4.5, top, 8, 6, top + 3, 9.5, "brass").box(10, top, 8, 11.5, top + 3, 9.5, "brass")
        m.box(3.2, top + 2.5, 8, 4.7, top + 5, 9.5, "brass").box(11.3, top + 2.5, 8, 12.8, top + 5, 9.5, "brass")
        m.box(3, hy + 4, 7, 4.5, hy + 5.5, 9, "cream").box(11.5, hy + 4, 7, 13, hy + 5.5, 9, "cream")
        m.box(7, hy - 1.6, 4.1, 9, hy, 5.1, "white")
    elif kind == "kiln":
        m.box(4.2, top, 4.2, 11.8, top + 1, 11.8, "ink")
        m.box(5.5, top + 1, 5.5, 10.5, top + 5, 10.5, "brick")
        m.box(6.5, top + 5, 6.5, 9.5, top + 6, 9.5, "amber")
    elif kind == "lamp":
        m.box(5, top, 5, 11, top + 1, 11, "brass")
        m.box(6.5, top + 1, 6.5, 9.5, top + 5, 9.5, "amber")
        for x in (5.5, 9.5):
            for z in (5.5, 9.5):
                m.box(x, top + 1, z, x + 1, top + 5, z + 1, "brass")
        m.box(5, top + 5, 5, 11, top + 6, 11, "brass")
        m.box(7.25, top + 6, 7.25, 8.75, top + 7, 8.75, "brass")
    elif kind == "fin":
        m.box(7.4, top, 4.5, 8.6, top + 4, 11.5, "teal")
        m.box(7.4, top + 4, 7.5, 8.6, top + 6.5, 11.5, "teal")
        m.box(3.5, hy + 2, 7, 4.5, hy + 5, 10, "teal").box(11.5, hy + 2, 7, 12.5, hy + 5, 10, "teal")
    elif kind == "crate":
        m.box(3.5, hy + 5.2, 3.5, 12.5, hy + 10.5, 12.5, "wood")
        m.box(3.3, hy + 7.2, 3.3, 12.7, hy + 8.4, 12.7, "brass")
        m.box(3.4, hy + 10.5, 3.4, 12.6, hy + 11.2, 12.6, "ink")
    elif kind == "dome":
        m.box(4, top, 4, 12, top + 2, 12, "steel")
        m.box(5, top + 2, 5, 11, top + 4, 11, "steel")
        m.box(6, top + 4, 6, 10, top + 5, 10, "steel")
        m.box(7.4, top + 0.5, 3.8, 8.6, top + 5.2, 8, "ink")


def lantern(m, x, y, z, colour):
    m.box(x, y + 3.6, z, x + 3, y + 4.4, z + 3, "brass")
    m.box(x + 0.3, y + 0.6, z + 0.3, x + 2.7, y + 3.6, z + 2.7, colour, glow=colour not in ("steel", "stone"))
    m.box(x, y, z, x + 3, y + 0.6, z + 3, "brass")


def keeper(kind, pose):
    state = pose.split("_")[0]
    m = Model(stone=state == "unknown")
    seated = state == "complete"
    dy = -3 if seated else 0
    lead = kind == "horns"
    if seated:
        m.box(4.5, 0, 0.5, 7.5, 3, 9.5, "ink").box(8.5, 0, 0.5, 11.5, 3, 9.5, "ink")
    else:
        m.box(4.5, 0, 6.5, 7.5, 6, 9.5, "ink").box(8.5, 0, 6.5, 11.5, 6, 9.5, "ink")
    m.box(4, 6 + dy, 5.5, 12, 16 + dy, 10.5, "cloak", tint=True)
    m.box(3.8, 8 + dy, 5.3, 12.2, 9.2 + dy, 10.7, "brass")
    if lead:
        m.box(3, 14.6 + dy, 5, 13, 16.2 + dy, 11, "brass")
    head(m, kind, 16 + dy)

    def arm_down(x):
        m.box(x, 8 + dy, 6.75, x + 2.5, 15.5 + dy, 9.25, "cloak", tint=True)
        m.box(x, 6.5 + dy, 6.75, x + 2.5, 8 + dy, 9.25, "cream")

    def arm_up(x):
        m.box(x, 13.5 + dy, 6.75, x + 2.5, 21 + dy, 9.25, "cloak", tint=True)
        m.box(x, 21 + dy, 6.75, x + 2.5, 22.5 + dy, 9.25, "cream")

    def arm_forward(x, y):
        m.box(x, y, 2, x + 2.5, y + 2.5, 8, "cloak", tint=True)
        m.box(x, y, 0.5, x + 2.5, y + 2.5, 2, "cream")

    left, right = 1.5, 12
    lamp_colour = LANTERN[state]
    if state in ("idle", "unknown"):
        arm_down(left); arm_down(right)
        lantern(m, left - 0.25, 2.2, 6.5, lamp_colour)
    elif state == "working":
        arm_down(left)
        lantern(m, left - 0.25, 2.2, 6.5, lamp_colour)
        if pose.endswith("a"):
            arm_up(right)
            m.box(right + 0.75, 21.5, 7.5, right + 1.75, 28, 8.5, "wood")
            m.box(right - 0.75, 26, 6.75, right + 3.25, 28.6, 9.25, "steel")
        else:
            arm_forward(right, 12)
            m.box(right + 0.75, 12.75, -5, right + 1.75, 13.75, 1.5, "wood")
            m.box(right, 10.6, -6.4, right + 2.5, 15.9, -4, "steel")
    elif state == "blocked":
        arm_down(left)
        lantern(m, left - 0.25, 2.2, 6.5, lamp_colour)
        arm_up(right)
        pole_x = right + 0.75
        m.box(pole_x, 20, 7.5, pole_x + 1, 32, 8.5, "wood")
        swing = 22.5 if pose.endswith("a") else -22.5
        m.box(pole_x - 8, 25.5, 7.7, pole_x, 31.5, 8.3, "alert", glow=True,
              rotation={"origin": [pole_x + 0.5, 28, 8], "axis": "y", "angle": swing})
    elif state == "reviewing":
        arm_down(left)
        lantern(m, left - 0.25, 2.2, 6.5, lamp_colour)
        arm_forward(right, 13.5)
        x = right - 1.5
        m.box(x + 2.25, 15.5, 0.6, x + 3.25, 17.5, 1.6, "brass")
        m.box(x, 17.5, 0.6, x + 5.5, 18.4, 1.6, "brass").box(x, 22.1, 0.6, x + 5.5, 23, 1.6, "brass")
        m.box(x, 18.4, 0.6, x + 0.9, 22.1, 1.6, "brass").box(x + 4.6, 18.4, 0.6, x + 5.5, 22.1, 1.6, "brass")
        m.box(x + 0.9, 18.4, 0.9, x + 4.6, 22.1, 1.3, "violet", glow=True)
    elif state == "complete":
        arm_down(left); arm_down(right)
        lantern(m, -2.5, 0, 6.5, lamp_colour)
    return m


def star_models():
    # One shape per kind of graph node, so type never depends on the tint.
    Model().box(6, 6, 6, 10, 10, 10, "white", tint=True).write("star", "file")
    Model().box(5.5, 5.5, 5.5, 10.5, 10.5, 10.5, "white", tint=True,
                rotation={"origin": [8, 8, 8], "axis": "z", "angle": 45}).write("star", "ticket")
    (Model().box(7.25, 2, 7.25, 8.75, 14, 8.75, "white", tint=True).box(2, 7.25, 7.25, 14, 8.75, 8.75, "white", tint=True)
     .box(7.25, 7.25, 2, 8.75, 8.75, 14, "white", tint=True).box(6, 6, 6, 10, 10, 10, "white", tint=True).write("star", "other"))
    (Model().box(5, 5, 5, 11, 11, 11, "white", tint=True).box(2, 7.4, 2, 14, 8.6, 14, "brass").write("star", "folder"))
    (Model().box(6.5, 6.5, 6.5, 9.5, 9.5, 9.5, "white", tint=True)
     .box(4, 4, 7.5, 12, 5, 8.5, "white", tint=True).box(4, 11, 7.5, 12, 12, 8.5, "white", tint=True)
     .box(4, 5, 7.5, 5, 11, 8.5, "white", tint=True).box(11, 5, 7.5, 12, 11, 8.5, "white", tint=True).write("star", "review"))
    Model().box(7.6, 0, 7.6, 8.4, 16, 8.4, "white", tint=True).write("star", "beam")


def pennant():
    """A small flag in the agent's own colour that stands behind its shoulder, so who is who reads from across the deck."""
    (Model().box(-1.5, 0, 12, -0.5, 30, 13, "wood").box(-1.8, 30, 11.7, -0.2, 31.2, 13.3, "brass")
     .box(-10.5, 22, 12.3, -1.5, 29, 12.7, "white", tint=True).box(-10.5, 21.4, 12.2, -1.5, 22, 12.8, "brass").write("prop", "pennant"))


def figures():
    swatch_sheet()
    for kind in KINDS:
        for pose in POSES:
            keeper(kind, pose).write("keeper", f"{kind}_{pose}")
    star_models()


# ---------------------------------------------------------------- mod icon, words, sounds

def mod_icon():
    image = Image.new("RGBA", (64, 64), P.NIGHT + (255,))
    draw = ImageDraw.Draw(image)
    draw.pieslice([12, 20, 52, 60], 180, 360, fill=P.SLATE + (255,), outline=P.BRASS + (255,))
    draw.rectangle([12, 40, 52, 54], fill=P.NIGHT_LIGHT + (255,), outline=P.BRASS + (255,))
    draw.rectangle([29, 20, 34, 40], fill=P.NIGHT_EDGE + (255,))
    for x, y in ((10, 10), (40, 8), (54, 22), (22, 14)):
        stamp(image, "star", x - 3, y - 3, P.STARLIGHT)
    save(image, "icon.png")


WORDS = {
    "block.block_agent_spaces.deck": "Observatory Deck", "block.block_agent_spaces.deck_inlay": "Inlaid Observatory Deck",
    "block.block_agent_spaces.wall": "Observatory Wall", "block.block_agent_spaces.brass": "Observatory Brass",
    "block.block_agent_spaces.board": "Ticket Board Panel", "block.block_agent_spaces.plinth": "Agent Plinth",
    "block.block_agent_spaces.lamp_idle": "Station Lamp (idle)", "block.block_agent_spaces.lamp_working": "Station Lamp (working)",
    "block.block_agent_spaces.lamp_blocked": "Station Lamp (blocked)", "block.block_agent_spaces.lamp_reviewing": "Station Lamp (reviewing)",
    "block.block_agent_spaces.lamp_complete": "Station Lamp (complete)", "block.block_agent_spaces.lamp_unknown": "Station Lamp (not known)",
    "key.category.block_agent_spaces.main": "Block Agent Spaces",
    "key.block_agent_spaces.give_work": "Give an agent work",
    "key.block_agent_spaces.needs_me": "Go to who needs me",
    "key.block_agent_spaces.graph": "Open the knowledge graph",
    "key.block_agent_spaces.team": "Show or hide the team strip",
    "subtitles.block_agent_spaces.needs_you": "An agent needs you",
    "subtitles.block_agent_spaces.finished": "An agent finished",
    "subtitles.block_agent_spaces.failed": "A run failed",
}

SOUNDS = {
    # name: ffmpeg filter graph. Short, quiet, and each with its own contour so they are told apart by ear.
    "needs_you": "sine=f=660:d=0.14[a];sine=f=880:d=0.22[b];[a][b]concat=n=2:v=0:a=1,afade=t=out:st=0.24:d=0.12,volume=0.55",
    "finished": "sine=f=523:d=0.10[a];sine=f=659:d=0.10[b];sine=f=784:d=0.26[c];[a][b][c]concat=n=3:v=0:a=1,afade=t=out:st=0.30:d=0.16,volume=0.45",
    "failed": "sine=f=220:d=0.18[a];sine=f=165:d=0.30[b];[a][b]concat=n=2:v=0:a=1,afade=t=out:st=0.30:d=0.18,volume=0.6",
}


def sounds():
    write_json(os.path.join(ASSETS, "sounds.json"), {
        name: {"subtitle": f"subtitles.{MOD}.{name}", "sounds": [f"{MOD}:{name}"]} for name in SOUNDS})
    if not shutil.which("ffmpeg"):
        print("ffmpeg not found: sound files left as they are")
        return
    os.makedirs(os.path.join(ASSETS, "sounds"), exist_ok=True)
    for name, graph in SOUNDS.items():
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-filter_complex", graph, "-ac", "1", "-ar", "44100",
                        "-c:a", "libvorbis", "-q:a", "3", "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact",
                        os.path.join(ASSETS, "sounds", name + ".ogg")], check=True)


def main():
    icon_sheet()
    blocks()
    figures()
    pennant()
    ui_assets()
    mod_icon()
    write_json(os.path.join(ASSETS, "lang", "en_us.json"), WORDS)
    sounds()
    print("art written to", os.path.relpath(ASSETS, ROOT))


if __name__ == "__main__":
    main()
