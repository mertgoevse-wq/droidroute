"""Self-test for the README asset palette gate (tools/generate_readme_assets.py).

The gate decides whether generated artwork is allowed into the repository. A gate
that is subtly wrong is worse than no gate: too loose and the grey wash this
exists to catch gets committed; too tight and real artwork is rejected forever.
So it is tested against images whose true mean is known exactly, written by hand
so the expected value does not depend on the code under test.

    python3 tools/check_asset_gate.py
"""
from __future__ import annotations

import importlib.util
import struct
import sys
import zlib
from pathlib import Path

HERE = Path(__file__).resolve().parent


def _load():
    spec = importlib.util.spec_from_file_location(
        "generate_readme_assets", HERE / "generate_readme_assets.py"
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def write_png(path: Path, pixels: list[tuple[int, int, int]], width: int, height: int) -> None:
    """Write an 8-bit truecolour PNG with no filtering, from an RGB pixel list."""
    raw = bytearray()
    for y in range(height):
        raw.append(0)  # filter type 0 — none
        for x in range(width):
            raw.extend(pixels[y * width + x])

    def chunk(kind: bytes, body: bytes) -> bytes:
        return (
            struct.pack(">I", len(body))
            + kind
            + body
            + struct.pack(">I", zlib.crc32(kind + body) & 0xFFFFFFFF)
        )

    path.write_bytes(
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(bytes(raw)))
        + chunk(b"IEND", b"")
    )


def cases(module) -> list[tuple[str, bool, str]]:
    """(name, should_pass, detail) for every gate decision worth pinning."""
    out: list[tuple[str, bool, str]] = []
    tmp = HERE.parent / ".gate_selftest"
    tmp.mkdir(exist_ok=True)

    def build(name: str, mean: float, size: int = 24) -> Path:
        path = tmp / f"{name}.png"
        # Round the value to an integer channel level: a constant image cannot
        # express a fractional mean, and the gate's inputs are 8-bit anyway.
        level = max(0, min(255, round(mean)))
        write_png(path, [(level, level, level)] * (size * size), size, size)
        return path

    # A near-black panel — what the design system actually wants.
    near_black = build("near_black", 14)
    ok, _ = module.palette_ok(near_black)
    out.append(("near-black panel is accepted", ok, "mean 14"))

    # The mid-grey wash the gate exists to reject.
    washed = build("washed", 77)
    ok, why = module.palette_ok(washed)
    out.append(("grey wash is rejected", not ok, why))

    # Fully black: nothing was drawn at all.
    black = build("black", 0)
    ok, why = module.palette_ok(black)
    out.append(("all-black is rejected as empty", not ok, why))

    # White.
    white = build("white", 255)
    ok, _ = module.palette_ok(white)
    out.append(("white is rejected", not ok, "mean 255"))

    # A file that is not an image must fail the gate, never pass it.
    fake = tmp / "notanimage.png"
    fake.write_bytes(b"this is not a png")
    ok, why = module.palette_ok(fake)
    out.append(("non-image is rejected", not ok, why))

    # A file that does not exist must fail the gate.
    ok, why = module.palette_ok(tmp / "absent.png")
    out.append(("missing file is rejected", not ok, why))

    # The decoder must agree with the true mean to within rounding.
    for name, expected in (("near_black", 14), ("washed", 77), ("white", 255)):
        measured = module.luma(tmp / f"{name}.png")
        delta = abs(measured - expected)
        out.append(
            (
                f"luma of {name} is exact",
                delta < 0.51,
                f"measured {measured:.2f}, expected {expected}",
            )
        )

    for leftover in tmp.glob("*.png"):
        leftover.unlink()
    tmp.rmdir()
    return out


def main() -> int:
    module = _load()
    failures = 0
    for name, passed, detail in cases(module):
        print(f"  {'ok  ' if passed else 'FAIL'} {name}  ({detail})")
        if not passed:
            failures += 1
    print(
        "asset palette gate: all checks passed"
        if not failures
        else f"asset palette gate: {failures} check(s) failed"
    )
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())
