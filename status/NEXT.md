# Next Task

**Resume here:** [`T-013 — Configurable port with collision handling`](../plan/phase-01-core-server/T-013-port-configuration.md)

| | |
|---|---|
| Phase | 01 — Core server |
| Depends on | T-012, T-005 |
| Parallel-safe | yes |
| Est. agent time | 45–90 min |

## Why this one

T-012 hat den Service mit dem echten Server verdrahtet: `ServerController` besitzt genau eine `HttpServer`-Instanz, `start()`/`stop()` sind idempotent, ein Bind-Konflikt landet als `Failed` mit lesbarem Grund in der Notification (15 JVM-Tests, 0 Fehler). Der Server lauscht aber noch hart auf dem Default 8787 aus `ServerConfig()`. T-013 macht die Portwahl konfigurierbar: persistiert, validiert im Bereich 1024–65535 und mit Kollisionsbehandlung (D-003).

## Before you start

```bash
git status --short                                 # must be clean
cat status/ERRORS.md                               # read the three open/accepted entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory must match this machine
python3 tools/check_plan_consistency.py           # plan, documents and tooling agree
scripts/preflight-secrets.sh
```

Beachte beim Lesen von `status/ERRORS.md`:

- **T-012 adb-Eintrag (accepted-risk):** Jede Verification mit `adb` läuft auf diesem Host ins Leere, weil proot kein Gerät attached hat. Prüfe solche Kriterien auf JVM-Ebene und logge das ausdrücklich, statt sie als bestanden zu markieren.
- **D-010 (Robolectric/ARM64):** reine JVM-Tests laufen, DAO-Tests nicht. Für T-013 heißt das: Port-Validierung und Kollisionslogik gehören in einen testbaren Typ ohne Android-Abhängigkeit (siehe D-012 für das Muster).
- **Media-Bridge-Quota:** `generate_image` war um 20:31Z mit HTTP 429 (Reset ~1h40m) blockiert. Für T-013 nicht relevant, aber vor README-Bildversuchen erneut prüfen.

Resolve this task's role labels through [`handbooks/09-skill-resolution.md`](../handbooks/09-skill-resolution.md). The project skills [`droidroute-task-runner`](../.claude/skills/droidroute-task-runner/SKILL.md) and [`droidroute-verification`](../.claude/skills/droidroute-verification/SKILL.md) apply to every task. The full inventory is [`status/TOOLING.md`](TOOLING.md).

## Two things the last task taught

1. **Framework-Fehler liegen selten an der Oberfläche.** Ktor meldet einen Portkonflikt als Coroutine-Cancellation; die `BindException` liegt tiefer in der Cause-Kette. Bevor ein Fehlertext in eine Notification geht, die ganze Kette lesen.
2. **Generierte Dateien nicht handeditieren.** `plan/**` gehört `tools/generate_plan.py`; Abnahmebelege gehören nach `logs/tasks/` und `status/PROGRESS.md`. Ein Hand-Tick dort bricht das Plan-Gate (siehe den T-011-Eintrag in ERRORS.md).

## After it is done

Update this file to point at `T-014`, tick T-013 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-013: Configurable port with collision handling"
```
