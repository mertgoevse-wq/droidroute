# Next Task

**Resume here:** [`T-002 — Android toolchain and SDK versions`](../plan/phase-00-foundation/T-002-android-toolchain.md)

| | |
|---|---|
| Phase | 00 — Foundation |
| Depends on | T-001 |
| Parallel-safe | yes |
| Est. agent time | 20–30 min |

## Why this one

The Android toolchain (AGP 8.7, Kotlin 2.0, JDK 17, compile SDK 35, min SDK 26) must be pinned and provably present before any Gradle build runs. T-001 proved the scripts work; this task proves the build toolchain is real and recorded.

## Before you start

```bash
git status --short                                # must be clean
cat status/ERRORS.md                              # must have no open entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory must match this machine
python3 tools/check_plan_consistency.py           # plan, documents and tooling agree
scripts/preflight-secrets.sh
```

Resolve this task's two role labels (`gradle-android` + `testing`) through [`handbooks/09-skill-resolution.md`](../handbooks/09-skill-resolution.md) — that table turns each label into the installed skills, plugins and MCP servers to load, and `python3 tools/check_skills.py` proves the mapping still points at something installed. The project skills [`droidroute-task-runner`](../.claude/skills/droidroute-task-runner/SKILL.md) and [`droidroute-verification`](../.claude/skills/droidroute-verification/SKILL.md) apply to every task. The full inventory is [`status/TOOLING.md`](TOOLING.md).

## After it is done

Update this file to point at `T-003`, tick T-002 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-002: Android toolchain and SDK versions"
```