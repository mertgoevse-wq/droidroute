# Next Task

**Resume here:** [`T-018 — Config persistence & rehydration`](../plan/phase-01-core-server/T-018-config-persistence-rehydration.md)

## Before you start

```bash
git status --short                                 # must be clean
cat status/ERRORS.md                               # open entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory
python3 tools/check_plan_consistency.py
scripts/preflight-secrets.sh
```

## Carried over from T-017

- `RequestIdPlugin` und `RequestLog` existieren. Die Request-Log-Senke in `HttpServer` ist noch leer (Default `{}`). Die Verdrahtung an `LogWriter` gehört in den Task, der den Server im Service startet.
- Die Robolectric-DAO-Tests (61) bleiben auf diesem ARM64-Host nicht ausführbar (`status/ERRORS.md`, accepted-risk). Die Suite endet mit genau diesen 61 Fehlern und sonst grün.

## Owner-Fragen (aus `README-spec.md` §9, vor Phase 03 fällig)

1. Provider-Reihenfolge in Phase 03: Bynara zuerst oder Planreihenfolge?
2. Local Models (Phase 08) vor oder nach dem Acceptance-Run (Phase 11)?
3. Screenshot-Matrix (Phase 16) vorbereiten oder erst wenn `adb` das Gerät sieht?
4. Free-Tier-Key: welcher Provider (Bynara, OpenRouter, Groq)?

## After it is done

Tick T-018 in [`PROGRESS.md`](PROGRESS.md), point this file to T-019, and commit both with the task:

```bash
scripts/step-commit.sh "T-018: Config persistence & rehydration"
```
