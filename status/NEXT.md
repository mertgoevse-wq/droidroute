# Next Task

**Resume here:** [`T-017 — Request logging middleware`](../plan/phase-01-core-server/T-017-request-logging-middleware.md)

| | |
|---|---|
| Phase | 01 — Core server |
| Depends on | T-015, T-016 |
| Parallel-safe | yes |
| Est. agent time | 50–100 min |

## Why this one

T-016 hat das Substrat zwischen Start-Floor und Request-Gate geliefert, das
`status/NEXT.md` previously als "vermisst" benannt hatte: named client keys, die
einzeln widerrufbar sind, ohne dass ein Server neu startet. Die Kette im
Request-Pfad steht damit vollständig — T-014 verhindert den Start ohne
Credential, T-015 beantwortet jede Anfrage ohne Credential mit einer 401 im
jeweiligen Protokoll-Dialekt, T-016 liefert die Credentials, gegen die so
verglichen werden kann.

Was fehlt, ist die Beobachtbarkeit. Der `AuthGate` loggt eine Zeile pro
Ablehnung (`auth deny surface=… cause=… path=…`), aber ein **erfolgreicher**
Request ist derzeit unsichtbar: keine Zeile, keine Latenz, kein
Zusammenhang zwischen Anfrage und Provider-Aufruf. T-017 schließt das.

## Before you start

```bash
git status --short                                 # must be clean
cat status/ERRORS.md                               # read the open/accepted entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory must match this machine
python3 tools/check_plan_consistency.py           # plan, documents and tooling agree
scripts/preflight-secrets.sh
```

## Vier Dinge, die T-016 gelehrt hat

1. **Die Grenze zwischen Verifier und Verzeichnis ist eine Architekturgrenze,
   keine Implementierungsdetailsache.** `ApiKeyVerifier` vergleicht gegen *einen*
   konfigurierten String und bleibt das auch. Der Store kam daneben, nicht
   hinein. Wer in T-022 die Verdrahtung baut, muss das nicht neu erfinden:
   `ClientKeyService.verify()` ist der Aufruf, den der Request-Pfad braucht —
   und der `AuthGate` bleibt eine reine Funktion aus Config und Header.

2. **`lastUsed` gehört in die `WHERE`-Klausel, nicht um den Aufruf herum.** Ein
   Read-then-Write im Kotlin wären zwei Roundtrips und ein Wettrennen zwischen
   zwei gleichzeitigen Anfragen. Dieselbe Regel gilt für T-017: alles, was eine
   Schreiboperation drosseln soll, gehört in die Bedingung, die die Datenbank
   atomar auswertet.

3. **Ein Test, der eine Eigenschaft behauptet, die er nicht beobachten kann,
   ist schlimmer als kein Test.** Bei der Konstanzzeit-Vergleichsschleife stand
   zunächst ein Test, der "kein Early Exit" behaupten wollte — er hätte nichts
   geprüft. `ClientKeyServiceTest` benennt stattdessen ausdrücklich, *was* nicht
   testbar ist, und pinnt den Teil, der es ist. Diese Trennung gehört in jeden
   weiteren Test.

4. **Auf diesem Host haben zwei bekannte Blocker eine gemeinsame Ursache.**
   Alle 61 roten Tests scheitern an *einer* Meldung: `The Robolectric native
   runtime is not supported on Linux (aarch64)`. Vor T-016 waren es 50, jetzt
   61, weil `ClientKeyDaoTest` dazugekommen ist — nicht weil etwas schlechter
   wurde. Grüne Tests gingen dabei von 142 auf 189. Wer hier „ein neuer Fehler"
   meldet, muss zuerst die Fehlerursache zählen, nicht die Fehlerzahl.

## Was T-017 nicht wiederholen darf

`Redactor` aus T-008 läuft bereits über **jede** Zeile, die in die App-Logs
geht. T-017 darf keinen zweiten Redaktionspfad bauen. Dasselbe gilt für das
Anschlussformat: `LogRecord` ist der eine Typ, den `LogWriter` schreibt.

## Offen für den Owner (aus `README-spec.md` §9)

Diese Fragen blockieren T-017 nicht und werden **nicht** pro Task gestellt. Sie
sind vor **Phase 03** fällig und stehen gebündelt in `README-spec.md` §9:

1. Provider-Reihenfolge in Phase 03 — Nutzerpriorität (Bynara zuerst) oder Planreihenfolge?
2. Local Models (Phase 08) — vor oder nach dem Acceptance-Run in Phase 11?
3. Screenshot-Matrix (Phase 16) — vorbereiten oder erst wenn `adb` das Gerät sieht?
4. Free-Tier-Key: welcher Provider (Bynara, OpenRouter, Groq)?

## After it is done

Update this file to point at `T-018`, tick T-017 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-017: Request logging middleware"
```
