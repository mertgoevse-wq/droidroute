# Next Task

**Resume here:** [`T-004 — Package structure and module boundaries`](../plan/phase-00-foundation/T-004-package-structure.md)

| | |
|---|---|
| Phase | 00 — Foundation |
| Depends on | T-003 |
| Parallel-safe | yes |
| Est. agent time | 30–60 min |

## Why this one

The Gradle skeleton compiles (T-003); now the actual Kotlin package layout must exist so later tasks know exactly where to put code. The architecture doc lists 11 packages; this task creates them with their first real types.

## Before you start

```bash
git status --short                                # must be clean
cat status/ERRORS.md                              # must have no open entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory must match this machine
python3 tools/check_plan_consistency.py           # plan, documents and tooling agree
scripts/preflight-secrets.sh
```

Resolve this task's two role labels (`kotlin-core` + `technical-writing`) through [`handbooks/09-skill-resolution.md`](../handbooks/09-skill-resolution.md) — that table turns each label into the installed skills, plugins and MCP servers to load, and `python3 tools/check_skills.py` proves the mapping still points at something installed. The project skills [`droidroute-task-runner`](../.claude/skills/droidroute-task-runner/SKILL.md) and [`droidroute-verification`](../.claude/skills/droidroute-verification/SKILL.md) apply to every task. The full inventory is [`status/TOOLING.md`](TOOLING.md).

## After it is done

Update this file to point at `T-005`, tick T-004 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-004: Package structure and module boundaries"
```