# tools/ — how the plan is produced

`plan/` is **generated**. The task files are built from the phase data in `tools/plan_data/`, so the 208 tasks stay consistent in structure and can be edited in one place.

```
tools/
├── generate_plan.py       # writes plan/phase-*/T-*.md and plan/INDEX.md
├── check_links.py         # every relative markdown link resolves
├── check_skills.py        # every plan role label is mapped; gaps in this machine's tooling are reported
├── check_design_slop.py   # the design gate from docs/14 (with --self-test)
├── check_asset_gate.py    # self-test for the README artwork palette gate
├── generate_readme_assets.py  # drives the global media bridge for README artwork
├── mcp_bridge.py          # stdio client for the global claude-media-bridge server
├── check_plan_consistency.py  # composes the above and adds id/dep/count/doc invariants
├── plan_data/
│   ├── common.py          # Task + Phase dataclasses, renderer input
│   ├── phase_00.py … phase_17.py
└── README.md
```

## Regenerate

```bash
python3 tools/generate_plan.py            # write all task files + INDEX.md
python3 tools/generate_plan.py --check    # verify the files on disk match the data
python3 tools/generate_plan.py --phase 6  # only phase 6
python3 tools/check_links.py              # every relative markdown link resolves
python3 tools/check_skills.py             # every role label is mapped; report what is not installed here
python3 tools/check_skills.py --require-tools   # …and fail on it too (CI pins the full tool set)
python3 tools/check_design_slop.py        # no banned aesthetic, no unmanaged value
python3 tools/check_asset_gate.py         # the artwork palette gate still rejects a grey wash
python3 tools/check_plan_consistency.py   # the whole set, plus ids, deps, counts and the code word
```

`check_plan_consistency.py` is the one to run when something feels off: it calls the other four and
adds the invariants none of them own (unique ids, backwards-only dependencies, no empty task,
every `T-0xx` in the documents exists, every stated task count matches reality).

## Adding or changing a task

1. Edit the relevant `phase_XX.py`: adjust the `T(...)` entry, or append a new one.
2. Run `python3 tools/generate_plan.py --phase XX`.
3. Check the diff: a new task must not renumber existing ones (ids are explicit, never positional).
4. Commit the data change **and** the generated files in the same commit, message `plan: <what changed>`.

Renumbering is forbidden: commit messages, status files and logs reference task ids, so ids are stable identifiers, not positions.

## Why a generator

208 hand-written files drift — one task loses its acceptance criteria, another grows a third style of heading. The generator guarantees:

- every task has the same required sections (`Goal`, `Skills`, `Deliverables`, `Steps`, `Acceptance criteria`, `Verification`, `Logging & Git`, `State after success`),
- dependencies and phase membership are declared once,
- `plan/INDEX.md` can never disagree with the folder contents — and CI enforces exactly that (`repo-hygiene.yml` → *Plan integrity*).

Generated does not mean generic: every task's goal, steps, deliverables and acceptance criteria are written by hand in the phase data. The generator only stamps the structure.


## README artwork

`generate_readme_assets.py` drives the global `claude-media-bridge` MCP server through
`mcp_bridge.py` and writes the result into `docs/assets/`.

Every generated file passes a **palette gate** first: the design system wants a
near-black panel, and the free image models reliably return a mid-grey wash instead —
an explicitly "almost pure black" prompt still came back at a mean luminance of
77/255 against the 14/255 of on-brand artwork. A file that fails the gate is deleted,
not committed. A washed-out rectangle with a caption under it is worse than no picture,
because it looks like the work and is not.

The gate reads PNG with the standard library only (zlib plus the five PNG filters), so
it runs on a PEP 668 host where Pillow cannot be installed. `check_asset_gate.py`
tests it against hand-built images with a known exact mean, and runs as part of
`check_plan_consistency.py`.

The header and mark are **not** generated. A 48 px mark has to be exact and has to
stay sharp when the README is viewed at any size; a diffusion model cannot do that,
and a blurry logo is not an improvement on a precise one. They are hand-drawn SVG in
the project's own tokens and diff cleanly in review.

### When generation fails

A 429 means the upstream quota is exhausted — wait for the reset and re-run. Do not
substitute a stock image or a hand-made mockup. If the bridge reports
`No Google credentials found`, run `claude-media-bridge login` once; that is what
unlocks Nano Banana 2 (`gemini-3.1-flash-image`), the only provider here that honours
the dark palette.
