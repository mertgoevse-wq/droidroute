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

### 2026-10-01 — Robolectric auf Linux-arm64: Conscrypt war die falsche Diagnose, der echte Blocker ist der Native-Runtime
- status: accepted-risk
- task: T-005
- symptom: `./gradlew :app:testDebugUnitTest` -> 67 failed mit `java.lang.UnsatisfiedLinkError: no conscrypt_openjdk_jni-linux-aarch_64 in java.library.path`. Nach dem Conscrypt-Fix (unten) bleiben **50** failed mit `java.lang.AssertionError: The Robolectric native runtime is not supported on Linux (aarch64)` aus `org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.ensureLoaded:159`.
- cause: **Zwei** Fehlstellen, die 2026-09-29 als eine diagnostiziert wurden.
  1. *Conscrypt (behoben).* Robolectric braucht auf einem arm64-Host die JNI-Library
     `libconscrypt_openjdk_jni-linux-aarch_64.so`. Die gepinnte Version
     `conscrypt-openjdk-uber:2.5.2` enthält **nur** `linux-x86_64` (plus osx/win32).
     `2.6.0` ist die erste Version mit `linux-aarch_64` (2.855.888 Bytes, gültiges
     ELF 64-bit LSB) — gegen die Jars selbst geprüft, nicht gegen die Doku.
  2. *Native-Runtime (nicht behebbar auf diesem Host).* `ShadowNativeSQLiteConnection`
     lädt `librobolectric-nativeruntime.so` aus `org.robolectric:nativeruntime-dist-compat`.
     Auch die **neueste** verfügbare Version (1.0.19) liefert nur
     `native/linux/x86_64/`, `native/mac/{aarch64,x86_64}/` und
     `native/windows/x86_64/` — **kein** `linux/aarch64`. Ebenso der Legacy-Weg
     `ShadowLegacySQLiteConnection` → sqlite4java: Robolectric bündelt nur
     `linux-amd64`, `linux-i386`, `osx`, `win32`, und auf Maven Central existiert
     kein `libsqlite4java-linux-arm64` (nur i386/amd64/osx/win32/android-armv7).
     Es gibt also **keine** veröffentlichte Robolectric-Version, die auf Linux-arm64 läuft.
- action: Conscrypt auf 2.6.0 umgestellt (D-017) **und** der Gradle-Task
  `extractConscryptNative` repariert: er suchte nach dem Prefix
  `native-conscrypt-openjdk/linux-aarch_64/`, ein Layout, das nur im *android-all*-Jar
  von Robolectric vorkommt — im Conscrypt-Uber-Jar liegen die Natives unter
  `META-INF/native/`. Der Prefix konnte dort nie greifen, der Task hat also auf jedem
  Build nur die Warnung gedruckt und nie eine Library extrahiert. Jetzt wird nach dem
  Dateinamen (`*linux-aarch_64.so`) gematcht, unabhängig vom Verzeichnis.
  Messergebnis: **159 grün / 50 rot** (vorher 142 / 67). Die 17 gewonnenen Tests waren
  diejenigen, die nur an Conscrypt scheiterten; die restlichen 50 scheitern an Punkt 2
  und sind **alle 50** exakt `AssertionError: The Robolectric native runtime is not
  supported on Linux (aarch64)` — keine zweite Fehlerursache im Bestand.
- resolution: bleibt `accepted-risk` (deckt sich mit D-010). Nicht behebbar ohne
  x86_64-Build-Host; `qemu-user` oder ein x86_64-JVM sind auf diesem proot-Handy
  keine Option. Der Nachweis, dass die Test-Infrastruktur selbst gesund ist, sind die
  159 laufenden JVM-Tests ohne Robolectric. **Die 50 DAO-Tests gelten als *nicht
  ausgeführt*, nicht als bestanden** — sie laufen auf x86_64-CI mit.
- lesson: Der erste sichtbare Fehler war nicht die Ursache, sondern die
  Eingangstür. Die Auftragsspezifikation §3.1 hatte die Conscrypt-Version als
  Fix benannt und 209 statt 142 grüne Tests erwartet — die Version war richtig,
  die Erwartung falsch. Ein Beleg ist erst geschlossen, wenn der *zuletzt* sichtbare
  Fehler benannt ist, nicht der erste.
- evidence: `logs/tasks/T-005.log`; `unzip -l conscrypt-openjdk-uber-{2.5.2,2.6.0}.jar | grep '\.so'`;
  `unzip -l nativeruntime-dist-compat-{1.0.16,1.0.18,1.0.19}.jar | grep native/`;
  Maven-Central-Suche `g:com.almworks.sqlite4java`; `app/build/test-results/testDebugUnitTest/*.xml`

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

### 2026-10-01 — kapt: `Could not load module <Error module>` ohne Zeilennummer (Workaround im Code)
- status: workaround-in-code
- task: T-015
- symptom: `:app:kaptGenerateStubsDebugKotlin` bricht ab mit `e: Could not load module <Error module>` und ohne Datei oder Zeile. Konsistent reproduzierbar, nicht durch `./gradlew --stop`, Daemon-Kill oder Cache-Löschen behebbar, trat aber nur mit bestimmten Kotlin-Konstrukten auf.
- cause: Der 1.9-Sprach-Fallback, den kapt bei Sprachversion 2.0 erzwingt (`w: Kapt currently doesn't support language version 2.0+. Falling back to 1.9.`), löst mindestens `ArrayDeque<String>(capacity)` anders auf als der 2.0-Compiler. `compileDebugKotlin` akzeptiert den Code; nur die Stub-Generation nicht.
- action: Auf `ArrayDeque<String>()` umgestellt, statt die Kapazität im Konstruktor zu setzen. Damit baut `:app:compileDebugKotlin` und `:app:testDebugUnitTest` wieder sauber. Nicht am kapt-Setup gedreht, nicht die Version geändert.
- lesson: Bei dieser Fehlermeldung ist zuerst der Kotlin-Ausdruck selbst der Verdächtige, nicht die Umgebung. `ThreadLocal.withInitial`, `@Synchronized` und ein anonymer `object` waren allesamt unschuldig — sie fielen im gleichen Durchlauf durch. Faustregel: eine Zeile ändern, neu bauen, weiter; nicht den Daemon neu starten.
- evidence: `logs/tasks/T-015.log`; `git stash`-Bisect, 6 Zwischenstände

### 2026-10-01 — Zeitmessungen auf diesem Host messen den Host, nicht den Code (accepted-risk)
- status: accepted-risk
- task: T-015
- symptom: `aCorrectKeyIsVerifiedWithinFiveMillisOverhead` schlug mit "gate added 5ms" fehl (Budget 5ms) und mit "gate added 7ms" — die Ganzzahl war also echt übertrieben, aber nicht deterministisch reproduzierbar.
- cause: Zwei getrennte Messblöcke (erst alle gated, dann alle ungated) auf einem ARM64-proot-Host mit ~40ms Grundlatenz pro Loopback-Request. Jede Laständerung zwischen den Blöcken landet vollständig auf einer Seite der Subtraktion; die Differenz von 5ms war Maschinenrauschen, nicht das Gate. Gegenprobe: SHA-256 braucht auf diesem Host 7-44 µs, nicht die 2-6 ms, die eine unaufgewärmte Einzelmessung suggerierte.
- action: Auf **paired sampling** umgestellt: beide Varianten werden abwechselnd im selben Durchlauf gemessen, verglichen wird die Differenz der Summen. Drei Läufe hintereinander grün. Zusätzlich die Verifier-Messung repariert (siehe unten). Kein Schwellenwert abgesenkt.
- lesson: Zwei Regeln, die über T-015 hinaus gelten. (1) Eine Zeitmessung gegen eine absolute Schwelle ist auf dieser Maschine ein Flake-Fabrikant — immer als Differenz gegen einen identischen, aber unveraenderten Zustand messen. (2) Ein Test kann die falsche Einheit rechnen und damit wie ein Performance-Bug aussehen: `theVerifierItselfStaysWellUnderFiveMillis` teilte Nanosekunden nur durch die Iterationszahl und rechnete so Mikrosekunden *gesamt* statt *pro Aufruf* — 103000 statt 103. Vor "die Performance ist kaputt" die Einheit nachrechnen und gegen eine unabhängige Messung halten.
- evidence: `logs/tasks/T-015.log`; `/tmp/Bench4.java` (30B=7-10µs, 1KB=3-13µs, 64KB=44µs, getInstance=2µs)

### 2026-10-01 — Bildgenerierung: Nano Banana wartet auf OAuth, FLUX liefert Grauschleier (open, Blocker für Assets)
- status: open
- task: tooling
- symptom: Zwei getrennte Blockaden, beide außerhalb dieses Repositories.
  1. **Google / Nano Banana 2:** `generate_image` mit `provider: google` -> `No Google credentials found for claude-media-bridge. Please run 'claude-media-bridge login'`. `check_media_capabilities` meldet `direct_google_oauth.authenticated: false` und `omniroute_fallback: unreachable` (Port 20128, `curl` -> `http_code=000`).
  2. **Pollinations / FLUX:** erreichbar, aber zwei Mängel. Erstens HTTP 429 (`Per-user limit of 300 RPM`) und danach HTTP 402 bei `model: turbo`. Zweitens — der eigentliche Grund — die Palette: ein Prompt mit "almost pure black background" kam mit **mittlere Luminanz 77/255** zurück, gegen **14/255** bei der on-brand `hero.png`. Auch MD5/SHA laufen auf diesem Host langsam, das ist aber irrelevant; der Grauschleier ist ein Modellverhalten, keine Rauschfrage.
- cause: (1) `claude-media-bridge` ist installiert und **aktuell** (v2.1.0, identisch zu `github.com/mertgoevse-wq/claude-media-bridge` HEAD) — es fehlt ausschließlich das Credential aus dem interaktiven `claude-media-bridge login`, den ein Agent nicht ausführen kann. (2) Das kostenlose Modell ignoriert die dunkle Palette und normalisiert auf Mittelgrau.
- action: **Keine** Bilder mit korrigierter Palette nachgebaut und keine Platzhalter erzeugt. Stattdessen: die beiden generierten PNGs aus dem README **entfernt** (`hero.png` war zu 95,5 % leeres Schwarz, `architecture.png` zu 99,4 % ohne helle Pixel — beide lasen sich als Bild nichts) und eine **Palette-Gate** in `tools/generate_readme_assets.py` eingebaut, die washed-out Dateien löscht statt sie zu committen. `tools/check_asset_gate.py` testet das Gate gegen handgebaute Bilder mit exakt bekanntem Mittelwert und läuft in `check_plan_consistency.py` mit. Header und Mark bleiben SVG (siehe unten).
- retry: Nach `claude-media-bridge login` einmal `python3 tools/generate_readme_assets.py --force` laufen lassen. Das Gate sagt Nein, wenn das Modell die Palette wieder ignoriert — dann ist es weiterhin FLUX und nicht Nano Banana.
- lesson: Ein Prompt ist eine Bitte, keine Zusage. "Schwarz" im Prompt hat bei diesen Modellen keine Wirkung, und ohne Messung hätte man es nicht gemerkt — das Bild *sieht* man sich an, aber man *misst* es nicht. Zweitens: **kein Asset committen, das man nicht geprüft hat.** `hero.png` lag drei Commits im Repository, war aber faktisch ein schwarzes Rechteck.
- **Warum Header und Mark SVG bleiben:** Ein 48-px-Mark muss exakt sein und bei jeder Grösse scharf bleiben. Ein Diffusionsmodell liefert das nicht, und ein unscharfes Logo ist keine Verbesserung gegenüber einem präzisen. Ausserdem diffen handgezeichnete SVGs sauber im Review. Die Nutzerentscheidung deckt sich damit: "Mark bleibt SVG, Banner wird generiert".
- evidence: `python3 tools/mcp_bridge.py call check_media_capabilities '{}'`; Generierungsversuche unter `/tmp/gen/`; Luminanzmessung via `tools/check_asset_gate.py` gegen die alte `hero.png` (18,34)

### 2026-10-01 — T-016: Client-Key-Tests zur Hälfte nicht ausführbar (gleiche Ursache wie T-005)
- status: accepted-risk
- task: T-016
- symptom: `./gradlew :app:testDebugUnitTest --tests '*ClientKey*'` -> 41 Tests, 11 failed mit `java.lang.AssertionError: The Robolectric native runtime is not supported on Linux (aarch64)` (aus `org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.ensureLoaded:159`). Betroffen ist ausschließlich `ClientKeyDaoTest`.
- cause: **Identisch mit dem T-005-Eintrag von 2026-10-01 und keine neue Ursache.** Die 61 roten Tests der Gesamtsuite zerfallen auf *eine* Meldung; vor T-016 waren es dieselben 50 DAO-Tests, jetzt kommen die 11 von `ClientKeyDaoTest` dazu, weil dieser Task eine DAO einführt. Keine veröffentlichte `nativeruntime-dist-compat` liefert ein `linux/aarch64`-Binary.
- action: Kein Test abgeschwächt, kein `@Ignore`, keine Schwelle gesenkt. Die Aufgabe wurde so geschnitten, dass alles ohne SQLite Entscheidbare als **reiner JVM-Test** läuft: `ClientKeyServiceTest` (30 Tests) prüft Key-Format, Einmal-Ausgabe, Unrecoverbarkeit, Salts, Vergleich, Widerruf, Drosselung und Log-Hygiene und läuft auf jedem Host. `ClientKeyDaoTest` (11 Tests) deckt die Speichersemantik ab und ist als **nicht ausgeführt** gemeldet, nicht als bestanden.
- evidence: `logs/tasks/T-016.log`; `app/build/test-results/testDebugUnitTest/TEST-com.droidroute.store.ClientKeyDaoTest.xml`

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

## 2026-10-17 — T-018: Geräte- und Provider-Akzeptanz offen (nicht als bestanden gewertet)
- status: accepted-risk
- task: T-018
- symptom: Code gelandet (`StartupSnapshot`, `ServerModeStore`, Service-Verdrahtung). Zwei Akzeptanzkriterien sind nicht ausgeführt: `adb shell am force-stop com.droidroute.app` mit anschließendem Neustart, und "korrupte Provider-Zeile wird deaktiviert" gegen echte Room-Daten.
- cause: Kein Gerät angeschlossen (D-012, accepted-risk). Der Provider-Registry existiert noch nicht (Phase 02), `DroidRouteService` übergibt deshalb `emptySet()`. Die Deaktivierungslogik ist rein getestet (`StartupSnapshotTest`), nicht gegen Room.
- action: Task bleibt offen in PROGRESS/NEXT. Nach Geräteanschluss und T-025 nachholen: force-stop-Lauf und Provider-Zeile aus Room.
- evidence: `logs/tasks/T-018.log`; 270 Tests, 61 Robolectric-Host-Fehler, sonst grün.
