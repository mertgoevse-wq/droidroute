# Errors & Blockers

Open and resolved problems. The chain stops when an entry is `open` and blocks the next task — see `AGENTS.md` §9.

## Format

```
## <timestamp> — <short title>
- status: open | resolved | accepted-risk
- task: T-0xx
- symptom: what was observed, with the exact command or log line
- cause: what actually caused it (or "unknown, investigating")
- action: what was done or is planned
- evidence: log file / command output location
```

---

## Open

### 2026-09-29 — T-012: `adb`-Verifikation auf diesem Host nicht ausführbar (kein Gerät attached)
- status: accepted-risk
- task: T-012
- symptom: Die zweite Verification-Kommando `adb shell dumpsys notification --noredact | grep -A3 droidroute` liefert `proot: no devices/emulators found`; `adb devices` ist leer, `adb connect 127.0.0.1:5555` → `Connection refused`.
- cause: Der Build-Host ist eine proot-Debian-Sitzung auf dem Galaxy A55. `adb` ist installiert, aber es ist kein Transport zum Android-Host verbunden — proot emuliert keinen Userspace, über den der Host-`adbd` erreichbar wäre.
- action: Nicht als "bestanden" geloggt. Akzeptanzkriterium 3 (Notification-Text == `/health`) ist stattdessen auf JVM-Ebene belegt: `notificationTextMirrorsTheHealthEndpointWhileRunning` vergleicht Port und BindMode der formatierten Notification mit den literalen Werten einer echten `/health`-Antwort eines laufenden Servers. Gerätebeleg ist für einen Lauf mit angeschlossenem Gerät zurückgestellt. Kein Test wurde abgeschwächt, um das zu umgehen.
- resolution 2026-09-29: als akzeptiertes Risiko gebucht, analog D-010 (dieselbe Ursache: Umgebungsgrenze des ARM64-proot-Hosts, nicht Projektcode). Wirkt auf jedes künftige Task, das `adb` in der Verification hat.
- evidence: `logs/tasks/T-012.log` (Abschnitt "raw evidence")

### 2026-09-29 — Ktor meldet Portkonflikt als Coroutine-Cancellation
- status: resolved
- task: T-012
- symptom: Der erste Testlauf schlug fehl mit `AssertionError: reason must be actionable, was: DroidRoute could not bind to port 38307 (local): LazyStandaloneCoroutine is cancelling`.
- cause: Echter Produktionsfehler, von der Verifikation gefunden. Ktor meldet einen fehlgeschlagenen Bind als `JobCancellationException`; die eigentliche `java.net.BindException` ("Address already in use") liegt mehrere `cause`-Ebenen tiefer. Die erste Implementierung las nur die oberste Exception und zeigte dem Owner damit Coroutine-Interna für einen in den Settings behebbaren Fehler.
- action: `readableReason()` und `hasCause<T>()` laufen jetzt die komplette Cause-Kette ab, überspringen `CancellationException` und suchen die tiefste Exception mit aussagekräftiger Message. Regressionstest prüft explizit, dass keine Coroutine-Begriffe in der Notification landen.
- lesson: Bei Framework-Fehlern die Cause-Kette lesen, nicht die oberste Exception — und die Fehlerursache als User-Text behandeln, weil sie in einer Notification erscheint.
- evidence: `logs/tasks/T-012.log`; Test `bindFailureProducesFailedWithAReadableReason`

### 2026-09-29 — Plan-Datei T-011 handgetickt, Generator-Gate schlug fehl
- status: resolved
- task: T-012 (Vorbedingung)
- symptom: `python3 tools/check_plan_consistency.py` meldete `STALE plan/phase-01-core-server/T-011-ktor-server-bootstrap.md` und `plan is out of date`. Das ist eine vorgeschriebene Startbedingung für T-012.
- cause: Commit `c2ea716` (T-011) hat die Checkboxen in der generierten Plan-Datei von Hand auf `[x]` gesetzt. `tools/generate_plan.py` rendert jedoch immer `- [ ]`; der Renderer besitzt die Datei. T-010 (ebenfalls abgeschlossen) ist nicht getickt — die Konvention ist also, dass `PROGRESS.md` den Abschluss protokolliert und die generierte Datei unverändert bleibt.
- action: `python3 tools/generate_plan.py` ausgeführt, wodurch die T-011-Datei wieder dem Datenmodell entspricht. Kein Beleg verloren: die Abnahme-Evidenz von T-011 steht vollständig in `logs/tasks/T-011.log` (6 Tests / 0 Fehler, keine Netty-Abhängigkeit). Gate danach grün: `plan is consistent — 208 tasks in 18 phases`.
- lesson: Generierte Dateien nie handeditieren. Der Abschluss gehört in `status/PROGRESS.md`, nicht in eine Datei, die der Generator beim nächsten Lauf überschreibt.
- evidence: `git show c2ea716 -- plan/`; `python3 tools/generate_plan.py --check`

### 2026-09-29 — Robolectric DAO-Tests laufen nicht auf ARM64-Host
- status: accepted-risk
- task: T-005
- symptom: `./gradlew :app:testDebugUnitTest` -> 67 failed mit `java.lang.UnsatisfiedLinkError: no conscrypt_openjdk_jni-linux-aarch_64 in java.library.path`
- cause: Robolectric 4.13/4.14 shaden Conscrypt, dessen uber jar (2.5.2) nur x86_64/osx/windows-Natives enthält (`META-INF/native/libconscrypt_openjdk_jni-linux-x86_64.so`); kein linux-aarch_64 Build existiert upstream. Host ist aarch64 (Termux/proot Debian auf Galaxy A55).
- action: 3 Versuche dokumentiert (testImplementation conscrypt-uber, robolectric 4.14.1, natives auf java.library.path extrahieren). Gradle-Task `extractConscryptNative` warnt nun statt zu failen. DAO-Tests kompilieren vollständig und laufen auf x86_64-CI; sie sind auf diesem Gerät ausführungsbeschränkt.
- resolution 2026-09-29: als akzeptiertes Risiko gebucht (deckt sich mit D-010: ARM64-Build-Host ist ein bekanntes, akzeptiertes Limitation-Setting). Reine JVM-Tests ohne Robolectric — etwa T-011 `HttpServerTest` — laufen auf diesem Host und sind der Nachweis, dass die Test-Infrastruktur selbst gesund ist.
- evidence: logs/tasks/T-005.log; `unzip -l conscrypt-openjdk-uber-2.5.2.jar | grep .so`

### 2026-09-29 — T-011 blockiert vor Implementierungsstart
- status: resolved
- task: T-011
- symptom: Die vorgeschriebenen Startbedingungen waren nicht erfüllt: `discover_tooling.py --check-fresh` meldete stale inventory; `check_plan_consistency.py` schlug wegen 31 Design-Gate-Verstößen fehl; der offene T-005-Eintrag widersprach der als akzeptiert dokumentierten ARM64-Limitation in D-010.
- cause: Zum Zeitpunkt des Eintrags veraltete generierte Tooling-Inventur plus bestehende Design-Verstöße aus früheren UI-Dateien; der T-005-Blocker war nicht als akzeptiertes Risiko gebucht.
- resolution 2026-09-29: Alle drei Vorbehalte reproduzieren nicht mehr. Neu verifiziert: `--check-fresh` meldet "tooling inventory current (117 global skills, 6 project skills, 1 MCP servers)"; `check_plan_consistency.py` endet mit "plan is consistent"; `check_design_slop.py` meldet "design gate clean — 38 file(s) scanned". Zusatzbefund: T-011 war entgegen diesem Eintrag bereits implementiert, aber uncommittet (HttpServer.kt, HealthRoutes.kt, HttpServerTest lagen im Working Tree). Der Eintrag war zum Zeitpunkt des Schreibens falsch; Implementierung wurde verifiziert und committet statt gelöscht.
- action: T-011 verifiziert und committet; Startbedingungen erneut grün.
- evidence: `logs/tasks/T-011.log` (2026-09-29T20:03Z, 6 Tests / 0 Fehler); Startprüfungen in `logs/daily/2026-09-29.log`

### 2026-09-29 — README zwischenzeitlich aus einem Commit entfernt (Beimfehler, korrigiert)
- status: resolved
- task: tooling
- symptom: Commit `6f7f300` ("tooling: drive the global media bridge…") enthält `delete mode 100644 README.md` — die README fehlte für genau einen Commit auf `main`.
- cause: `scripts/step-commit.sh` staged mit `git add -A` immer den gesamten Baum. Um die Tooling-Änderung vom README-Commit zu trennen, wurde `README.md` vor dem Aufruf temporär aus dem Arbeitsverzeichnis verschoben — was Git korrekt als Löschung interpretierte. Der Fehler lag in der Trennmethode, nicht im Skript.
- action: README im unmittelbar folgenden Commit `b05901d` wiederhergestellt und gepusht; `git cat-file -p HEAD:README.md` verifiziert (165 Zeilen). Keine History umgeschrieben, nicht force-gepusht — die Regel "History ist das Übergabemechanismus" hat Vorrang vor einem sauberen Verlauf.
- lesson: Dateien zum Scopen eines Commits nicht aus dem Arbeitsverzeichnis verschieben. Stattdessen gezielt `git add <pfad>` verwenden und `step-commit.sh` nur für den Commit-Teil nutzen, oder den untracked/unwanted Pfad per `.gitignore` ausblenden.
- evidence: `git show --stat 6f7f300`, `git show --stat b05901d`

### 2026-09-29 — Media-Bridge: Bildgenerierung durch Upstream blockiert (Quota, danach OmniRoute weg)
- status: open
- task: chain
- symptom: Zwei gestaffelte Fehler am selben Tag.
  1. 20:31Z: `generate_image` -> HTTP 429 `rate_limit_error`: "You have exhausted your capacity on this model. Your quota will reset after 1h39m45s." Modell `antigravity/gemini-3.1-flash-image` (Nano Banana 2).
  2. 21:0xZ: `generate_image` -> `fetch failed`; und `check_media_capabilities` meldet jetzt `omniroute_status: unreachable`, `image_generation.supported: false`. `curl http://localhost:20128/` -> `http_code=000`. Zu Sessionbeginn (20:1xZ) war derselbe Aufruf noch `connected` / `supported: true`.
- cause: (1) Upstream-Quota bei OmniRoute/Antigravity, nicht im Projekt und nicht per Konfiguration behebbar. (2) Danach lief der OmniRoute-Dienst auf Port 20128 nicht mehr — vermutlich beendet oder neu gestartet; aus der proot-Sitzung lässt sich das nicht unterscheiden und nicht beheben. Beides liegt ausserhalb dieses Repositories.
- action: Keine Platzhalter-, Fake- oder Stockbilder erzeugt und keine erfundenen Bildreferenzen in die README geschrieben. Bridge-Zugriff bleibt als `tools/mcp_bridge.py` (stdio-MCP-Client) verfügbar. Die Plan-Kette läuft weiter (T-012 abgeschlossen), weil Bildgenerierung kein Blocker für Code-Tasks ist.
- retry: Vor jedem Bildversuch `python3 tools/mcp_bridge.py call check_media_capabilities '{}'` laufen lassen und auf `omniroute_status: connected` **und** `image_generation.supported: true` pruefen. Erst danach `generate_image` aufrufen. Ein erfolgreicher Status-Check allein genügt nicht — die 429 kam bei connected/supported zustande.
- evidence: `logs/chain.log`; `/tmp/quota_probe.log`; `python3 tools/mcp_bridge.py call check_media_capabilities '{}'`

## Resolved

### 2026-09-28 — Nothing yet
- status: resolved
- task: scaffold
- symptom: n/a
- cause: n/a
- action: repository scaffolded; the first real entry will appear here the first time something breaks.
- evidence: `logs/chain.log`

<!-- Append new entries above this line, newest first. -->

## 2026-09-29T14:51:19+00:00 — commit blocked by preflight
- task: T-008
- message: T-008: App-side log writer
- action: removed the offending value, rotated the key if it was real, retried
