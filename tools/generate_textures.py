#!/usr/bin/env python3
"""
Generates Redstone Stuff item textures.

The art is code rather than a binary blob on purpose: a 16x16 item texture is small enough that a
pixel map is more reviewable in a diff than a PNG, and regenerating is deterministic. Run:

    python3 tools/generate_textures.py

It writes the SAME PNG to both the Java and Bedrock pack trees. That is deliberate -- the two
editions must show the same art, and copying from one source removes the chance of them drifting.

Texture rules that are not negotiable (Minecraft enforces them, not us):
  * square, power-of-two dimensions. A single non-power-of-two texture in a pack degrades or
    disables mipmapping GAME-WIDE, not just for that item.
  * RGBA. The transparent background must really be alpha 0, not white.
"""

from pathlib import Path

from PIL import Image

REPO = Path(__file__).resolve().parent.parent
JAVA_TEXTURE = REPO / "src/main/resources/pack/assets/redstone_stuff/textures/item/redstone_sword.png"
BEDROCK_TEXTURE = REPO / "src/main/resources/bedrock/textures/items/redstone_sword.png"
JAVA_PACK_ICON = REPO / "src/main/resources/pack/pack.png"
BEDROCK_PACK_ICON = REPO / "src/main/resources/bedrock/pack_icon.png"

# Pack icons are square too; 128 is the conventional size and a power of two.
PACK_ICON_SIZE = 128
PACK_ICON_BACKGROUND = (24, 20, 22, 255)  # subtly dark, so the crimson blade pops
PACK_ICON_BORDER = (58, 16, 18, 255)      # faint redstone-dark frame

# Redstone dust in Minecraft reads as a saturated crimson that brightens with signal strength.
# The blade uses that ramp -- dark edge, body, lit highlight -- so it looks powered rather than
# merely red. The handle is the vanilla stick brown so the item still reads as a sword at 16px.
PALETTE = {
    ".": (0, 0, 0, 0),          # transparent
    "L": (255, 106, 106, 255),  # blade highlight, the lit edge
    "B": (196, 23, 28, 255),    # blade body, redstone crimson
    "D": (110, 14, 18, 255),    # blade shadow edge
    "P": (255, 176, 176, 255),  # power glint on the blade
    "g": (140, 140, 140, 255),  # guard, lit face
    "G": (90, 90, 90, 255),     # guard, shadow face
    "h": (107, 78, 48, 255),    # handle, lit face
    "H": (59, 42, 30, 255),     # handle, shadow face
}

# 16x16, proportioned like the vanilla diamond/iron sword sprite. The blade is a bold
# diagonal band four pixels across its horizontal cut (about three across its short axis):
# highlight (L) on the upper-left edge, two body pixels (B), shadow (D) on the lower-right
# edge, tapering to a clean point in the top-right corner, with a couple of powered glints
# (P) that do not break the band. The guard is a 2px-thick bar perpendicular to the blade
# (along the other diagonal), extending clearly past the blade on both sides, lit face
# up-left (g) and shadow face down-right (G). The short 2px grip continues the blade's
# centre line down-left and simply runs out at the bottom-left corner, tapering to a
# final dark pixel the way the vanilla sword's grip does -- no separate pommel colour.
REDSTONE_SWORD = [
    "..............LB",
    "............LBBD",
    "...........LBBD.",
    "..........LBPD..",
    ".........LBBD...",
    "........LBBD....",
    ".......LPBD.....",
    "......LBBD......",
    ".gG..LBBD.......",
    "..gGBBBD........",
    "...gG...........",
    "..hHgG..........",
    ".hH..gG.........",
    "hH..............",
    "H...............",
    "................",
]


def render(rows, palette):
    size = len(rows)
    if any(len(row) != size for row in rows):
        raise ValueError("texture must be square")
    if size & (size - 1):
        raise ValueError(f"texture side {size} is not a power of two")

    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    pixels = image.load()
    for y, row in enumerate(rows):
        for x, key in enumerate(row):
            if key not in palette:
                raise KeyError(f"row {y} column {x} uses undefined palette key {key!r}")
            pixels[x, y] = palette[key]
    return image


def render_pack_icon(sword):
    """The sword art scaled up with nearest-neighbour on a subtly dark framed background.

    Nearest-neighbour only: any smoothing filter would blur the pixel art. The sword is
    scaled by an integer factor (16 -> 112, x7) and centered, so every source pixel maps
    to a crisp 7x7 block.
    """
    if PACK_ICON_SIZE & (PACK_ICON_SIZE - 1):
        raise ValueError(f"pack icon side {PACK_ICON_SIZE} is not a power of two")

    icon = Image.new("RGBA", (PACK_ICON_SIZE, PACK_ICON_SIZE), PACK_ICON_BACKGROUND)
    pixels = icon.load()
    border = 2
    for y in range(PACK_ICON_SIZE):
        for x in range(PACK_ICON_SIZE):
            if x < border or y < border or x >= PACK_ICON_SIZE - border or y >= PACK_ICON_SIZE - border:
                pixels[x, y] = PACK_ICON_BORDER

    scale = (PACK_ICON_SIZE - 16) // sword.width  # x7: integer scale, 8px margin all round
    scaled = sword.resize((sword.width * scale, sword.height * scale), Image.NEAREST)
    offset = (PACK_ICON_SIZE - scaled.width) // 2
    icon.paste(scaled, (offset, offset), scaled)
    return icon


def main():
    image = render(REDSTONE_SWORD, PALETTE)
    for target in (JAVA_TEXTURE, BEDROCK_TEXTURE):
        target.parent.mkdir(parents=True, exist_ok=True)
        image.save(target, "PNG", optimize=True)
        print(f"wrote {target.relative_to(REPO)} ({image.width}x{image.height})")

    icon = render_pack_icon(image)
    for target in (JAVA_PACK_ICON, BEDROCK_PACK_ICON):
        target.parent.mkdir(parents=True, exist_ok=True)
        icon.save(target, "PNG", optimize=True)
        print(f"wrote {target.relative_to(REPO)} ({icon.width}x{icon.height})")

    preview = image.resize((image.width * 24, image.height * 24), Image.NEAREST)
    preview_path = REPO / "target" / "redstone_sword_preview.png"
    preview_path.parent.mkdir(parents=True, exist_ok=True)
    preview.save(preview_path, "PNG")
    print(f"wrote {preview_path.relative_to(REPO)} (preview only, not shipped)")


if __name__ == "__main__":
    main()
