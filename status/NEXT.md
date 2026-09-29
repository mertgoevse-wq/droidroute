# Next Task

**Resume here:** [`T-014 — Bind modes and the enforced auth floor`](../plan/phase-01-core-server/T-014-bind-modes-and-auth-floor.md)

| | |
|---|---|
| Phase | 01 — Core server |
| Depends on | T-013 |
| Parallel-safe | yes |
| Est. agent time | 45–90 min |

## Why this one

T-013 hat den Port besitzer-editierbar gemacht: `PortAllocator` validiert den Bereich 1024–65535, prüft Belegung durch echtes Bind-and-Release und schlägt den nächsten freien Port vor, ohne je die Einstellung zu ändern. `PortSettingStore` persistiert den Port über DataStore, überlebt einen Prozessneustart und liefert Validierungsfehler als `lastMessage` für die UI (38 JVM-Tests, 0 Fehler, dreimal stabil wiederholt). T-014 setzt darauf auf: der Server kann bisher nur `LOCAL` und `EXTERNAL` binden, und nichts verhindert ein externes Bind ohne API-Key — genau die Lücke, die D-004 als auth floor schließt.

## Before you start

```bash
git status --short                                 # must be clean
cat status/ERRORS.md                               # read the open/accepted entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory must match this machine
python3 tools/check_plan_consistency.py           # plan, documents and tooling agree
scripts/preflight-secrets.sh
```

Beachte beim Lesen von `status/ERRORS.md`:

- **T-012 adb-Eintrag (accepted-risk):** Jede Verification mit `adb` läuft auf diesem Host ins Leere, weil proot kein Gerät attached hat. Prüfe solche Kriterien auf JVM-Ebene und logge das ausdrücklich, statt sie als bestanden zu markieren.
- **D-010 (Robolectric/ARM64):** reine JVM-Tests laufen, DAO-Tests nicht. Für T-014 heißt das: die Auth-Floor-Logik gehört in einen Typ ohne Android-Abhängigkeit (siehe D-012 für das Muster).
- **DataStore-Instanz je Datei:** DataStore wirft, solange zwei Instanzen auf derselben Datei leben. Für T-014 relevant, falls der Auth-Floor den Key aus dem Settings-Store liest — `SettingsDataStore.get(context)` ist der einzige zulässige Weg, keinen neuen `PreferenceDataStoreFactory` daneben zu bauen.
- **Media-Bridge-Quota:** `generate_image` war um 20:31Z mit HTTP 429 (Reset ~1h40m) blockiert. Für T-014 nicht relevant, aber vor README-Bildversuchen erneut prüfen.

Resolve this task's role labels through [`handbooks/09-skill-resolution.md`](../handbooks/09-skill-resolution.md). The project skills [`droidroute-task-runner`](../.claude/skills/droidroute-task-runner/SKILL.md) and [`droidroute-verification`](../.claude/skills/droidroute-verification/SKILL.md) apply to every task. The full inventory is [`status/TOOLING.md`](TOOLING.md).

## Two things the last task taught

1. **Ein Fixture, das „belegt" modelliert, muss die Assertion überleben.** `ServerSocket().use { … localPort }` gibt den Port zurück *und* schließt den Socket — der Code unter Test prüfte dann einen freien Port, und der Test prüfte die falsche Sache. Zwei Tests fielen mit einem `ClassCastException` auf `Accepted` statt `Busy`; das sah wie ein Produktionsfehler aus und war keiner.
2. **Harte Portnummern in Tests sind keine freien Ports.** `setPort(90211) wurde abgelehnt, weil 90211 auf diesem Host belegt war; das Ergebnis `8787` las sich wie ein Persistenzfehler. Der Store hatte recht, der Test behauptete etwas über die Portallokation dieser Maschine.

## After it is done

Update this file to point at `T-015`, tick T-014 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-014: Bind modes and the enforced auth floor"
```
