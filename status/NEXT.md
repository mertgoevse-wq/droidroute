# Next Task

**Resume here:** [`T-012 — Service ↔ server wiring and lifecycle states`](../plan/phase-01-core-server/T-012-service-server-wiring.md)

| | |
|---|---|
| Phase | 01 — Core server |
| Depends on | T-011, T-007 |
| Parallel-safe | yes |
| Est. agent time | 45–90 min |

## Why this one

T-011 hat den Ktor-CIO-Server verifiziert (6 Tests, 0 Fehler; `/health` liefert version/uptime/port/bindMode; kein Netty auf dem Classpath). Der Server ist start- und stoppbar, wird aber noch von niemandem gestartet. T-012 verdrahtet ihn mit dem Foreground-Service aus T-007, damit es eine einzige Quelle der Wahrheit für `running`/`starting`/`stopping`/`failed` gibt.

## Before you start

```bash
git status --short                                # must be clean
cat status/ERRORS.md                              # must have no open entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory must match this machine
python3 tools/check_plan_consistency.py           # plan, documents and tooling agree
scripts/preflight-secrets.sh
```

Resolve this task's two role labels through [`handbooks/09-skill-resolution.md`](../handbooks/09-skill-resolution.md) — that table turns each label into the installed skills, plugins and MCP servers to load, and `python3 tools/check_skills.py` proves the mapping still points at something installed. The project skills [`droidroute-task-runner`](../.claude/skills/droidroute-task-runner/SKILL.md) and [`droidroute-verification`](../.claude/skills/droidroute-verification/SKILL.md) apply to every task. The full inventory is [`status/TOOLING.md`](TOOLING.md).

## After it is done

Update this file to point at `T-012`, tick T-011 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-012: Service ↔ server wiring and lifecycle states"
```