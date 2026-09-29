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
        if rc == 0:
            print(f"  ok   {spec['filename']}: {out[:120]}")
        else:
            failures += 1
            print(f"  FAIL {spec['filename']}: {out[:400]}", file=sys.stderr)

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
