# Next Task

**Resume here:** [`T-015 — Auth gate middleware`](../plan/phase-01-core-server/T-015-auth-gate-middleware.md)

| | |
|---|---|
| Phase | 01 — Core server |
| Depends on | T-014 |
| Parallel-safe | yes |
| Est. agent time | 45–90 min |

## Why this one

T-014 hat den Auth-Floor durchgesetzt: `BindPolicy` kodiert die Matrix aus docs/05-security.md (local erlaubt none/api_key/oauth, lan und external nur mit Credential), `ServerController.start()` fragt sie **vor** `serverFactory()` und lehnt ab, ohne einen Socket zu berühren. Drei Bind-Modi existieren jetzt (`BindMode.LOCAL/LAN/EXTERNAL`), die Adresszuordnung liegt einmalig auf `BindMode.host`, und die Zustimmung für `EXTERNAL` ist in `ExternalConsentStore` persistiert (frisch installiert: nein). Was fehlt, ist die andere Hälfte: T-014 garantiert, dass ein **nicht gestarteter** Server ohne Credential nicht existiert — der gestartete Server beweist noch nichts, solange er auf jede Anfrage antwortet. Genau das ist T-015.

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
- **D-010 (Robolectric/ARM64):** reine JVM-Tests laufen, DAO-Tests nicht. Der Stand nach T-014 ist: **110 JVM-Tests grün, 67 Robolectric-Tests mit `UnsatisfiedLinkError`** — genau die 67 aus dem ERRORS-Eintrag, keine weiteren. Wenn die Zahl steigt, ist etwas Neues kaputt; wenn sie fällt, wurden Tests entfernt.
- **DataStore-Instanz je Datei:** `SettingsDataStore.get(context)` ist der einzige zulässige Weg. `ExternalConsentStore` wird im Service über genau diesen Weg gebaut, nie mit einem zweiten `PreferenceDataStoreFactory` daneben.
- **Media-Bridge-Quota:** `generate_image` war um 20:31Z mit HTTP 429 blockiert, und um 21:49Z war OmniRoute auf Port 20128 gar nicht erreichbar (`curl` → `http_code=000`). Für Code-Tasks irrelevant, aber vor jedem Bildversuch erneut prüfen.

## Drei Dinge, die T-014 gelehrt hat

1. **Ein Zustand beweist keine Absicht.** `ServerState.Failed` heißt sowohl „Floor hat abgelehnt" als auch „Bind fehlgeschlagen". Die Tests zählen deshalb die Aufrufe von `serverFactory`: 0 bei einer Ablehnung, 1 bei einem gültigen Start. Ein Controller, der den Server erst baut und dann prüft, besteht die Zustands-Assertions und fällt hier durch.
2. **Die Prüfreihenfolge ist eine Produktentscheidung.** Aktuell gilt: Credential-Floor zuerst, dann fehlender Key, dann external-Zustimmung. Der Grund steht in `BindPolicy.evaluate` — die Ablehnung soll das *erste* Ding nennen, das der Owner reparieren muss, nicht das dritte. T-015 darf diese Reihenfolge nicht still ändern; die Tests in `BindPolicyTest` pinnen sie.
3. **Ein Test-Fixture, der die falsche Regel prüft, sieht aus wie ein Produktionsfehler.** Zwei Fixtures aus T-014 fielen so: die erlaubten Paare sind 7, nicht 9, und ein `EXTERNAL + API_KEY`-Fixture ohne Key läuft in `MISSING_API_KEY`, nicht in `EXTERNAL_CONSENT_MISSING`. Beides war ein Fehler im Test, nicht im Code — und die Reihenfolge-Entscheidung in Punkt 2 ist nur deshalb jetzt dokumentiert.

## Was T-015 nicht wiederholen darf

Die Matrix ist in `BindPolicy` **nicht** zu duplizieren. Das Gate liest `ServerConfig.requireAuth()` — dieselbe Definition, die `BindPolicy` benutzt. Ein zweites `if (authMode == NONE)` im Middleware-Pfad wäre die erste Stelle, an der der Floor auseinanderlaufen kann.

## After it is done

Update this file to point at `T-016`, tick T-015 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-015: Auth gate middleware"
```
