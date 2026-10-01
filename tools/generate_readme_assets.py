#!/usr/bin/env python3
"""Generate the DroidRoute README artwork through the global media bridge.

The art direction is not invented here — it is transcribed from
`docs/14-design-system.md` §4 ("dark bakelite panel, engraved labels, signal
lamps, brass terminals"), §4.2 (the Signalweg is the signature element) and
§4.3 (gradient/glass hero is a rejected default). Section 5.2 of the same
document is the reason every prompt bans glow and glass: the product's own
rule is "depth strategy = borders only".

Usage:
    python3 tools/generate_readme_assets.py            # generate anything missing
    python3 tools/generate_readme_assets.py --force    # regenerate existing files
    python3 tools/generate_readme_assets.py --check    # only report what is missing

Requires `tools/mcp_bridge.py` (the stdio client for the global
`claude-media-bridge` MCP server). Generation is billed against an upstream
quota; a 429 is reported, never worked around with a stock image.
"""
from __future__ import annotations

import argparse
import subprocess
import sys
from pathlib import Path


REPO = Path(__file__).resolve().parent.parent
ASSETS = REPO / "docs" / "assets"
BRIDGE_CLIENT = REPO / "tools" / "mcp_bridge.py"

# Shared negative space, transcribed from docs/14 §4.1 and §4.3.
NO_SLOP = (
    "ABSOLUTELY NO: glass, frosted or translucent panels, liquid glass, "
    "glassmorphism, neon glow, glowing orbs, lightbulbs, lens flare, bloom, "
    "bokeh, gradient mesh, purple-blue cyberpunk gradient, gradient hero, "
    "skeuomorphic bevels, neomorphic soft-shadow extrusion, 3D isometric "
    "render, glossy reflections, chrome, holographic UI, generic AI-art look."
)

ASSETS_SPEC = [
    {
        "filename": "hero",
        "aspect_ratio": "16:9",
        "doc": "docs/assets/hero.png",
        "prompt": (
            "A wide editorial poster illustration of an AI request router running "
            "on a phone, drawn as a precise technical schematic. A single vertical "
            "signal path runs down the left: one client line enters, passes through "
            "a square switch junction, and splits into several provider lines, each "
            "ending in a small circular lamp. One lamp is lit amber, one is dim "
            "green, one is dark; a small square marker sits partway along the path. "
            "STYLE: flat vector, International Typographic Style, screen-printed "
            "poster, strict grid, hairline strokes, hard edges, generous negative "
            "space, matte finish with subtle paper grain. COLOR: near-black warm "
            "charcoal background, hairline lines in warm off-white, exactly one "
            "brass-amber accent for the active line and lamp, rest of the palette "
            "desaturated. MOOD: a working instrument panel at night — quiet, "
            "engineered, legible, precise. " + NO_SLOP
        ),
    },
    {
        "filename": "architecture",
        "aspect_ratio": "16:9",
        "doc": "docs/assets/architecture.png",
        "prompt": (
            "A wide editorial technical diagram of a local AI gateway, drawn as a "
            "clean schematic poster. Left column: three stacked abstract client "
            "rectangles (a terminal, an editor, an agent). They all connect with "
            "hairline lines into one bold horizontal line meeting a single square "
            "node at the center labelled only by position, not text. From that node "
            "hairline lines fan out to the right column: four provider rectangles and "
            "one small local-model rectangle, each with a tiny circular status lamp. "
            "Below the fan, one dashed return line loops back left, indicating "
            "responses. STYLE: flat vector, International Typographic Style, "
            "screen-printed technical poster, strict grid, hairline strokes, hard "
            "edges, no text or lettering anywhere, generous negative space, matte "
            "paper texture. COLOR: near-black warm charcoal background, hairline "
            "lines in warm off-white, one brass-amber accent line, muted slate and "
            "olive for secondary elements, small green and red lamps only. MOOD: "
            "quiet, engineered, legible. " + NO_SLOP
        ),
    },
]


def call_bridge(tool: str, args: dict) -> tuple[int, str]:
    proc = subprocess.run(
        [sys.executable, str(BRIDGE_CLIENT), "call", tool,
         __import__("json").dumps(args)],
        capture_output=True, text=True, cwd=REPO,
    )
    return proc.returncode, (proc.stdout + proc.stderr).strip()


# The palette gate --------------------------------------------------------------
#
# A prompt asking for "near-black" is a request, not a guarantee. FLUX and the
# SD/LCM models behind the free provider reliably ignore it and return a mid-grey
# wash: measured on 2026-10-01, an explicitly "almost pure black" prompt still
# came back with a mean luminance of 77/255, against the 14/255 of the artwork
# that actually matches docs/14 §4. A file that fails this gate is not written
# into the repository — a washed-out rectangle with a caption under it is worse
# than no picture, because it looks like the work and is not.
#
# The thresholds are deliberately loose on the dark side (a little lightening is
# survivable) and strict on the washed-out side, because that is the failure mode
# that actually occurs.

MAX_MEAN_LUMA = 40   # 0-255; the design system wants a near-black panel
MIN_MEAN_LUMA = 4    # fully black means the image failed to render at all


def _png_luma(path: Path) -> float:
    """Mean luminance of a PNG, decoded with nothing but the standard library.

    Pillow is the obvious tool here and is deliberately not used: it cannot be
    installed on a PEP 668 host without breaking the system Python, and a check
    that only runs on some machines is a check that quietly does not run. PNG is
    a container around zlib-compressed scanlines, so reading it is a few dozen
    lines and no dependency.
    """
    import struct
    import zlib

    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("not a PNG")

    pos, idat, width = 8, bytearray(), None
    height = bit_depth = color_type = None
    while pos < len(data):
        (length,) = struct.unpack(">I", data[pos:pos + 4])
        kind = data[pos + 4:pos + 8]
        body = data[pos + 8:pos + 8 + length]
        if kind == b"IHDR":
            width, height, bit_depth, color_type = struct.unpack(">IIBB", body[:10])
        elif kind == b"IDAT":
            idat += body
        elif kind == b"IEND":
            break
        pos += 12 + length

    if width is None:
        raise ValueError("no IHDR chunk")
    if bit_depth != 8 or color_type not in (2, 6):
        # 2 = truecolour, 6 = truecolour + alpha. Anything else needs unfiltering
        # for a bit depth or channel layout this gate was not written for, and
        # guessing would make the gate wrong in the direction that passes.
        raise ValueError(f"unsupported PNG (depth {bit_depth}, colour type {color_type})")

    channels = 3 if color_type == 2 else 4
    stride = width * channels
    raw = zlib.decompress(bytes(idat))
    if len(raw) < (stride + 1) * height:
        raise ValueError("truncated image data")

    # Undo the per-scanline filters. Only the five standard PNG filter types.
    out = bytearray(stride * height)
    prev = bytearray(stride)
    src = 0
    for y in range(height):
        filter_type = raw[src]
        line = bytearray(raw[src + 1:src + 1 + stride])
        src += stride + 1
        if filter_type == 1:
            for i in range(channels, stride):
                line[i] = (line[i] + line[i - channels]) & 0xFF
        elif filter_type == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 0xFF
        elif filter_type == 3:
            for i in range(stride):
                left = line[i - channels] if i >= channels else 0
                line[i] = (line[i] + ((left + prev[i]) >> 1)) & 0xFF
        elif filter_type == 4:
            for i in range(stride):
                a = line[i - channels] if i >= channels else 0
                b = prev[i]
                c = prev[i - channels] if i >= channels else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pred = a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)
                line[i] = (line[i] + pred) & 0xFF
        elif filter_type != 0:
            raise ValueError(f"unknown PNG filter {filter_type}")
        out[y * stride:(y + 1) * stride] = line
        prev = line

    # Sample on a grid: a 2000px poster is millions of pixels and stepping
    # through every one of them in Python is slower than the generation itself.
    step = max(1, min(width, height) // 300)
    total = count = 0
    for y in range(0, height, step):
        row = y * stride
        for x in range(0, width, step):
            i = row + x * channels
            total += 0.2126 * out[i] + 0.7152 * out[i + 1] + 0.0722 * out[i + 2]
            count += 1
    return total / count


def luma(path: Path) -> float:
    """Mean relative luminance of an image, 0-255."""
    if path.suffix.lower() == ".png":
        return _png_luma(path)
    try:
        from PIL import Image
    except ImportError as error:
        raise ValueError(
            "reading a JPEG needs Pillow (pip install Pillow); "
            "PNG is read without any dependency"
        ) from error
    img = Image.open(path).convert("RGB")
    w, h = img.size
    step = max(1, min(w, h) // 400)
    pixels = img.load()
    total = count = 0
    for y in range(0, h, step):
        for x in range(0, w, step):
            r, g, b = pixels[x, y]
            total += 0.2126 * r + 0.7152 * g + 0.0722 * b
            count += 1
    return total / count


def palette_ok(path: Path) -> tuple[bool, str]:
    """Whether an image is dark enough to belong to this design system."""
    if not path.exists():
        return False, "no file was written"
    try:
        mean = luma(path)
    except Exception as error:  # noqa: BLE001 - any decode failure is a failed gate
        return False, f"could not be read ({error})"
    if mean > MAX_MEAN_LUMA:
        return False, (
            f"mean luminance {mean:.0f}/255 is above {MAX_MEAN_LUMA} — the model "
            f"ignored the dark palette and returned a grey wash. Re-run with a "
            f"provider that honours it (Nano Banana via `claude-media-bridge login`)."
        )
    if mean < MIN_MEAN_LUMA:
        return False, f"mean luminance {mean:.0f}/255 is black — nothing was drawn"
    return True, f"mean luminance {mean:.0f}/255"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--force", action="store_true", help="regenerate existing files")
    ap.add_argument("--check", action="store_true", help="report only, generate nothing")
    args = ap.parse_args()

    missing = [a for a in ASSETS_SPEC if not (REPO / a["doc"]).exists()]
    if missing:
        print(f"missing artwork: {', '.join(a['doc'] for a in missing)}")
    else:
        print("all artwork present")

    if args.check:
        return 0

    todo = ASSETS_SPEC if args.force else missing
    if not todo:
        print("nothing to generate (use --force to regenerate)")
        return 0

    rc, out = call_bridge("check_media_capabilities", {})
    if rc != 0:
        print(f"media bridge unreachable:\n{out}", file=sys.stderr)
        return 1
    print("bridge reachable; generating…")

    failures = 0
    for spec in todo:
        rc, out = call_bridge(
            "generate_image",
            {
                "prompt": spec["prompt"],
                "filename": spec["filename"],
                "aspect_ratio": spec["aspect_ratio"],
                "sync_to_gallery": False,
                "output_dir": str(ASSETS),
            },
        )
        if rc != 0:
            failures += 1
            print(f"  FAIL {spec['filename']}: {out[:400]}", file=sys.stderr)
            continue

        written = ASSETS / (spec["filename"] + ".png")
        if not written.exists():
            written = ASSETS / (spec["filename"] + ".jpg")
        passed, why = palette_ok(written)
        if not passed:
            written.unlink(missing_ok=True)
            failures += 1
            print(f"  REJECT {spec['filename']}: {why}", file=sys.stderr)
        else:
            print(f"  ok   {spec['filename']}: {why}")

    if failures:
        print(
            "\nGeneration failed. A 429 means the upstream model quota is "
            "exhausted — wait for the reset, then re-run. Do not substitute a "
            "stock image or a hand-made mockup: the README must show real output.",
            file=sys.stderr,
        )
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
