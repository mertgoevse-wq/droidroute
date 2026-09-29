# Next Task

**Resume here:** [`T-005 — Storage foundation (Room + DataStore)`](../plan/phase-00-foundation/T-005-storage-foundation.md)

| | |
|---|---|
| Phase | 00 — Foundation |
| Depends on | T-004 |
| Parallel-safe | yes |
| Est. agent time | 45–90 min |

## Why this one

The package layout exists (T-004); now the actual persistence seams must be built so later tasks can store real data. Room for structured data (providers, keys, quota, usage) and DataStore for scalar preferences.

## Before you start

```bash
git status --short                                # must be clean
cat status/ERRORS.md                              # must have no open entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory must match this machine
python3 tools/check_plan_consistency.py           # plan, documents and tooling agree
scripts/preflight-secrets.sh
```

Resolve this task's two role labels (`persistence-room` + `testing`) through [`handbooks/09-skill-resolution.md`](../handbooks/09-skill-resolution.md) — that table turns each label into the installed skills, plugins and MCP servers to load, and `python3 tools/check_skills.py` proves the mapping still points at something installed. The project skills [`droidroute-task-runner`](../.claude/skills/droidroute-task-runner/SKILL.md) and [`droidroute-verification`](../.claude/skills/droidroute-verification/SKILL.md) apply to every task. The full inventory is [`status/TOOLING.md`](TOOLING.md).

## After it is done

Update this file to point at `T-006`, tick T-005 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-005: Storage foundation (Room + DataStore)"
```