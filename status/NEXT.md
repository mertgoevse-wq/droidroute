# Next Task

**Resume here:** [`T-011 — Ktor server bootstrap`](../plan/phase-01-core-server/T-011-ktor-server-bootstrap.md)

| | |
|---|---|
| Phase | 01 — Core server |
| Depends on | T-007, T-003 |
| Parallel-safe | yes |
| Est. agent time | 60–120 min |

## Why this one

Phase 00 ist komplett (T-001…T-010 verifiziert). Jetzt mountet der erste Core-Server-Task den Ktor-Server in den Foreground-Service aus T-007.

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