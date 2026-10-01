# Next Task

**Resume here:** [`T-016 — Client API key generation, hashing and revocation`](../plan/phase-01-core-server/T-016-client-api-keys.md)

| | |
|---|---|
| Phase | 01 — Core server |
| Depends on | T-015, T-006 |
| Parallel-safe | yes |
| Est. agent time | 50–100 min |

## Why this one

T-015 hat den Auth-Floor auf der Anfragezeitseite geschlossen. `AuthGate.decide()` ist eine reine Funktion ohne Ktor-Typen, die Matrix aus `docs/02-protocols.md` liegt als `Decision` mit `Cause.MISSING`/`INVALID` vor, und die 401 bekommt den Dialekt der aufgerufenen Surface. Der Server installiert das Gate in `ApplicationCallPipeline.Plugins`, **vor** `routing { }` — der Integrationstest zählt, dass der Handler bei einer 401 nie gelaufen ist.

Der Auth-Floor steht damit auf beiden Seiten: T-014 verhindert den *Start* ohne Credential, T-015 verhindert die *Antwort* ohne Credential. Was noch fehlt, ist das Substrat dazwischen — T-015 vergleicht gegen `ServerConfig.apiKey`, einen einzelnen konfigurierten String. Der Owner soll aber *named client keys* minten können, einzeln widerrufen, mit `lastUsed`. Genau das ist T-016.

## Before you start

```bash
git status --short                                 # must be clean
cat status/ERRORS.md                               # read the open/accepted entries
python3 scripts/discover_tooling.py --check-fresh  # tooling inventory must match this machine
python3 tools/check_plan_consistency.py           # plan, documents and tooling agree
scripts/preflight-secrets.sh
```

## Vier Dinge, die T-015 gelehrt hat

1. **Eine Kette von Ursachen ist eine Kette von Entscheidungen.** `Cause.MISSING` und `Cause.INVALID` dürfen nicht zusammenfallen, weil die Antwort dem Client damit sagt, *welchen* von zwei Fehlern er beheben muss. Dieselbe Regel gilt für T-016: ein widerrufener Key, ein unbekannter Key und ein leeres Feld sind drei Zustände mit drei verschiedenen Absichten, auch wenn am Ende alle drei ein 401 sind.

2. **Die Korrektheitsgrenze des Verifiers ist eine Zeitgrenze auf dieser Maschine.** `ApiKeyVerifier` cacht den Digest des erwarteten Keys und hält den `MessageDigest` pro Thread. Der Hot Path liegt damit bei ~100 µs statt ~12 ms. Für T-016 heißt das: **keine Zeitmessung gegen eine absolute Schwelle schreiben.** Auf diesem ARM64-proot-Host schwankt ein einzelner Loopback-Request um Zehnmillisekunden, und eine Messung, die den Host statt des Codes misst, ist ein Flake-Fabrikant.

   Das Muster, das T-015 verwendet hat und das T-016 übernehmen sollte: **paired sampling.** Dieselbe Operation wird abwechselnd gegen zwei Zustände gemessen (mit Gate / ohne Gate), und verglichen wird die Differenz der Summen. Alles, was auf beiden Seiten gleich ist — Socket, Client, Scheduler — fällt heraus. Ein einzelner Block pro Seite ist genau die Formel, die hier 5 ms statt 7 ms und beim zweiten Lauf 39 ms statt 46 ms ergab.

3. **Ein Test, der die falsche Einheit rechnet, sieht aus wie ein Performance-Bug.** `theVerifierItselfStaysWellUnderFiveMillis` teilte die verstrichenen Nanosekunden nur durch die Iterationszahl und erhielt damit Mikrosekunden *gesamt* — ein tausendfach zu großer Wert, der aussah wie eine 100-fache Budgetüberschreitung. Der echliche Durchschnitt waren 103 µs. Bevor eine Zeitmessung als Bug gemeldet wird: die Einheit nachrechnen und die Zahl gegen eine unabhängige Messung derselben Sache halten.

4. **Der kapt-Compiler lügt bei bestimmten Konstruktoren.** `ArrayDeque<String>(32)` ließ `kaptGenerateStubsDebugKotlin` mit `Could not load module <Error module>` abbrechen — ohne Zeilennummer, ohne Nennung des Konstruktors, konsistent reproduzierbar und durch keinen Neustart zu beheben. `ArrayDeque<String>()` an derselben Stelle kompiliert. Wenn dieser Fehler auftaucht: die suspects sind Kotlin-Konstrukte, die der 1.9-Fallback (den kapt bei Sprachversion 2.0 erzwingt) anders auflöst — nicht der Cache, nicht der Speicher, nicht `ThreadLocal`.

## Was T-016 nicht wiederholen darf

Der Vergleich in `ApiKeyVerifier.verify()` ist **request-seitig** und arbeitet gegen den Key, der gerade in `ServerConfig` steht. Die *persistierte* Form — gesalzen, im Vault, einzeln widerrufbar — ist eine eigene Schicht und gehört nach `vault/` und `store/`, nicht in den Verifier. `docs/05-security.md` trennt die beiden; wer die Grenze verwischt, baut entweder eine Abhängigkeit vom Store in den Request-Pfad oder umgekehrt.

## After it is done

Update this file to point at `T-017`, tick T-016 in [`PROGRESS.md`](PROGRESS.md), and commit both in the same commit as the task:

```bash
scripts/step-commit.sh "T-016: Client API key generation, hashing and revocation"
```
