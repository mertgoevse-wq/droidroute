#!/usr/bin/env python3
"""Check that every role label in the plan resolves to something installed.

    python3 tools/check_skills.py            # labels are mapped; report gaps in tooling
    python3 tools/check_skills.py --require-tools   # …and fail on a gap (CI)

Three questions, three failure modes:

1. Does every label used in ``tools/plan_data/`` have a row in
   ``handbooks/09-skill-resolution.md``?  (A missing row means the agent has no
   idea which tool to load and will improvise.)
2. Does every ``skill:`` / ``plugin:`` / ``mcp:`` token in that page exist in
   ``status/tooling.json``?  (A token for a library that is not installed is a
   silent no-op, which is worse than an error.)
3. Does the table still earn its space — are there rows no task uses?

Question 1 is a property of *this repository* and always fails the run.
Question 2 is a property of *the machine you are standing on*, and the same
repository is used from machines with very different tool sets — a build agent
inside a phone, a developer laptop, CI. Hard-failing on it means the gate is
red on every reduced host, and a gate that is always red is a gate nobody
reads. So a gap is reported by name, by default, and only fails under
``--require-tools``, which is what CI runs.

Exit code 0 when every label is mapped (and, with --require-tools, when every
token is installed), 1 otherwise.
Rows that no task uses are reported as warnings only: a label may be added
ahead of the task that needs it.
"""

from __future__ import annotations

import argparse
import importlib.util
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA_DIR = ROOT / "tools" / "plan_data"
RESOLUTION = ROOT / "handbooks" / "09-skill-resolution.md"
INVENTORY = ROOT / "status" / "tooling.json"

TOKEN = re.compile(r"\b(skill|plugin|mcp):([a-z0-9][a-z0-9._-]*)")
ROW = re.compile(r"^\|\s*`([a-z0-9][a-z0-9-]*)`\s*\|(.+)\|\s*$")


def load_plan_labels() -> dict[str, int]:
    """Role labels used by the plan, with the number of tasks using each."""
    sys.path.insert(0, str(DATA_DIR))
    labels: dict[str, int] = {}
    for path in sorted(DATA_DIR.glob("phase_*.py")):
        spec = importlib.util.spec_from_file_location(path.stem, path)
        if spec is None or spec.loader is None:  # pragma: no cover
            raise RuntimeError(f"cannot load {path}")
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        for task in module.TASKS:
            for name, _role in task.skills:
                labels[name] = labels.get(name, 0) + 1
    return labels


def load_installed() -> tuple[set[str], set[str], set[str]]:
    """(skills, plugins, mcp servers) actually present on this machine."""
    data = json.loads(INVENTORY.read_text(encoding="utf-8"))
    skills = set(data.get("global_skills", [])) | set(data.get("project_skills", []))
    plugins = {entry["name"].split("@", 1)[0] for entry in data.get("plugins", [])}
    servers: set[str] = set()
    for entry in data.get("mcp_servers", []):
        if isinstance(entry, str):
            servers.add(entry)
        elif isinstance(entry, dict) and "name" in entry:
            servers.add(entry["name"])
    return skills, plugins, servers


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument(
        "--require-tools",
        action="store_true",
        help="also fail when a mapped skill/plugin/MCP server is not installed here",
    )
    args = ap.parse_args()

    for path in (RESOLUTION, INVENTORY):
        if not path.exists():
            print(f"missing {path.relative_to(ROOT)} — run the scaffolding first")
            return 1

    text = RESOLUTION.read_text(encoding="utf-8")
    used = load_plan_labels()
    skills, plugins, servers = load_installed()

    rows: dict[str, str] = {}
    for line in text.splitlines():
        match = ROW.match(line)
        if match:
            rows.setdefault(match.group(1), match.group(2))

    problems: list[str] = []
    missing_tools: list[str] = []

    # 1 — every plan label has a row
    for label in sorted(used):
        if label not in rows:
            problems.append(f"label `{label}` is used by {used[label]} task(s) but has no row in {RESOLUTION.name}")

    # 2 — every token resolves to something installed
    seen: set[tuple[str, str]] = set()
    for kind, name in TOKEN.findall(text):
        if (kind, name) in seen:
            continue
        seen.add((kind, name))
        if kind == "skill" and name not in skills:
            missing_tools.append(f"skill:`{name}` is referenced but not installed (see status/TOOLING.md)")
        elif kind == "plugin" and name not in plugins:
            missing_tools.append(f"plugin:`{name}` is referenced but not installed")
        elif kind == "mcp" and name not in servers:
            missing_tools.append(f"mcp:`{name}` is referenced but not configured (inventory lists {len(servers)})")

    unused = sorted(set(rows) - set(used))

    for line in problems:
        print(f"FAIL  {line}")
    for line in missing_tools:
        print(f"{'FAIL' if args.require_tools else 'WARN'}  {line}")
    for label in unused:
        print(f"WARN  row `{label}` is not used by any task")

    if problems:
        print(f"\n{len(problems)} problem(s) in the skill resolution")
        return 1

    if missing_tools:
        verb = "problem" if args.require_tools else "tool(s) not installed on this machine"
        print(
            f"\n{len(missing_tools)} {verb}. Every role label is mapped, so the plan is "
            f"intact; the agent must record which substitute it used for each affected task."
        )
        return 1 if args.require_tools else 0

    print(
        f"skill resolution ok — {len(used)} labels used, {len(rows)} rows, "
        f"{len(seen)} tool tokens all installed"
        + (f", {len(unused)} unused row(s)" if unused else "")
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
