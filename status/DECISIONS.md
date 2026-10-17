# Decisions

Design decisions that are **settled**. Do not re-open one without a new entry that supersedes it and names the reason. Runtime data does not belong here — this is the "why" record.

## Format

```
### D-0xx — <decision>
- date: YYYY-MM-DD
- context: what forced a choice
- decision: what was chosen
- alternatives: what was rejected, and why
- consequences: what this makes easy or hard later
```

---

### D-001 — Android-native in Kotlin + Jetpack Compose
- **date:** 2026-09-28
- **context:** The owner wants an OmniRoute-equivalent gateway that runs as a real app on a Galaxy A56, not a Node service in Termux.
- **decision:** Kotlin 2.0 + Jetpack Compose, Material 3, single-module app in v1 with clean package boundaries.
- **alternatives:** Flutter and React Native (rejected: a reliable long-running background server needs a platform-level foreground service, and Flutter/RN would still need a Kotlin plugin layer); a Termux-only shell service (rejected: no UI, no Keystore, no app lifecycle).
- **consequences:** Best battery and background behaviour; slower to build than a cross-platform UI. All UI work must be Compose-native.

### D-002 — Foreground service with a persistent notification
- **date:** 2026-09-28
- **context:** Android kills background processes aggressively; the gateway must survive while the owner uses other apps.
- **decision:** `startForeground` with a `dataSync` service type and an ongoing notification showing port, bind mode and request count.
- **alternatives:** Battery-optimisation exemption as a requirement (rejected as a hard requirement — fragile across OEMs); WorkManager (rejected: not for long-lived listeners).
- **consequences:** No hidden settings the owner must find. `POST_NOTIFICATIONS` becomes a first-run permission request.

### D-003 — Default port 8787, user-configurable
- **date:** 2026-09-28
- **context:** OmniRoute's default is 20128; the owner wants both usable during migration and wants to choose the port himself.
- **decision:** Default 8787, editable in Settings, persisted in DataStore, validated against the 1024–65535 range and against collisions.
- **alternatives:** Reusing 20128 (rejected: needless collision with a running OmniRoute).
- **consequences:** `scripts/termux-setup.sh --port` must be re-run after a port change; the app shows the exact commands to copy.

### D-004 — Key vault in Android Keystore, mask 5/5, reveal once
- **date:** 2026-09-28
- **context:** The phone will hold many provider credentials for a long-running unattended agent.
- **decision:** AES-256-GCM with a Keystore-wrapped key; plaintext shown once at entry; afterwards `first5••••last5`; a second reveal requires device-credential confirmation; clipboard clears after 60 s.
- **alternatives:** `EncryptedSharedPreferences` (rejected: deprecated API surface); plaintext files (rejected outright).
- **consequences:** A key cannot be recovered from the phone without the device credential; the owner needs the export feature for device migration.

### D-005 — Secrets never enter the repository
- **date:** 2026-09-28
- **context:** Logs and status files are pushed continuously by an autonomous agent.
- **decision:** Manifest examples carry placeholders only; a redactor runs on every log line and API response; `scripts/preflight-secrets.sh` blocks any commit matching known key shapes.
- **alternatives:** Encrypted key backup committed to the repo (rejected by the owner — a private repo can still leak).
- **consequences:** Device migration uses a local encrypted export, not the repository.

### D-006 — One task file = one commit on `main`
- **date:** 2026-09-28
- **context:** The chain must be resumable by a different model at any point.
- **decision:** Subject `T-0xx: <task title>`, one commit per task, checkpoint tags before risky tasks, no branches, no force-push.
- **alternatives:** Feature branches with PRs (rejected: the agent would review its own work; more ceremony per task with no review value).
- **consequences:** `git log` maps 1:1 to the plan and is the primary resume index.

### D-007 — Four protocol surfaces on one port
- **date:** 2026-09-28
- **context:** Agents speak different dialects; the owner wants Google software to connect directly too.
- **decision:** OpenAI (`/v1/*`), Anthropic (`/v1/messages`), Gemini (`/v1beta/*`), plus DroidRoute-native helper endpoints, all on one port with one auth gate.
- **alternatives:** Separate ports per format (rejected: more configuration for the owner, more listeners to keep alive).
- **consequences:** One router engine must normalise three shapes; the protocol layer is the biggest single module.

### D-008 — Local models out-of-process via Termux in v1
- **date:** 2026-09-28
- **context:** An embedded llama.cpp (JNI) build is weeks of work and bloats the APK; the owner already runs Termux.
- **decision:** Resolve llama.cpp in Termux/Debian, manage it as an external process, register it as a normal provider. Embedded runtime is a post-v1 spike with a recorded go/no-go.
- **alternatives:** Embedded-only (rejected for v1); skip local models (rejected — the owner asked for them as a feature).
- **consequences:** The app and Termux must both run for local inference; the Termux bridge (RUN_COMMAND intent) becomes a hard dependency for that feature only.

### D-009 — Vault-Typen konsolidiert, SecretMask ersetzt (T-006)
- **date:** 2026-09-29
- **context:** T-004 legte `VaultTypes.kt` mit suspend-Interface `KeyVault` und `SecretMask` an; T-006 benötigt das dokufixe Masking (>12 → first5••••last5, ≤12 → first3+••••) und ein konkretes Speicherformat.
- **decision:** Das Interface `KeyVault` bleibt Vertrag (jetzt mit `revealOnce`, `maskOf`, `rotateKey`, `CharArray`-Plaintext); `SecretMask` wird durch `Masking` ersetzt (dokufix); `VaultRecord` (version+iv+ciphertext) ist das einzige Speicherformat; Implementierung heißt `AesGcmKeyVault` mit injizierbarem `VaultStorage`/`VaultKeyProvider` (JVM-testbar).
- **alternatives:** Zwei parallele Mask-Formate (rejected: Spec-Verstoß, Verwirrung).
- **consequences:** Alle späteren Key-Speicherungen laufen über `AesGcmKeyVault`; T-004s Platzhalter-Typen sind entfernt.

### D-010 — Robolectric-DAO-Tests: ARM64-Limitation akzeptiert
- **date:** 2026-09-29
- **context:** Der Build-Host (Galaxy A55, Termux/proot Debian, aarch64) kann Robolectric-Tests nicht ausführen: Conscrypt (von Robolectric geshaded) liefert keinen linux-aarch_64-Native.
- **decision:** DAO-Tests verbleiben in der Suite und laufen auf x86_64-CI; der Gradle-Task `extractConscryptNative` warnt auf ARM64 statt zu failen. Kein Test wurde entfernt oder abgeschwächt.
- **alternatives:** Tests auf JVM-Klassen ohne android.* umstellen (rejected: Room-In-Memory-Tests brauchen das Android-Framework; Ausführung auf CI ist die dokumentierte Verification-Straße).
- **consequences:** Verification auf diesem Gerät deckt JVM-Tests (vault, später protocols/routing) voll ab; DAO-Tests brauchen CI. Sobald CI läuft (T-009), ist die Straße dokumentiert.

### D-011 — Logging-Typen konsolidiert, LoggingTypes.kt entfernt (T-008)
- **date:** 2026-09-29
- **context:** T-004 legte `LoggingTypes.kt` an (suspend `LogWriter`-Interface, `TaskLog`/`ChainLog`/`JsonValue`-Scaffold) — un-referenziert und kollidierend mit T-008s echten Deliverables; zudem triegt der Kotlin-2.0.20-FIR-Bug bei `@Serializable`-Data-Classes mit JsonObject-Feld.
- **decision:** `LogRecord` wird manuell serialisiert (buildJsonObject, Shell-Feldordnung exakt, gegen Goldenrecord getestet); `LogWriter` ist Channel-basiert mit Sync-Ack-Flush; das T-004-Scaffold entfaellt. `provider/ProviderTypes.kt` behält sein eigenes `JsonValue` (dort Domänentyp, nicht Logging).
- **alternatives:** kotlinx-@Serializable beibehalten (rejected: FIR-Bug auf 2.0.20; Field-Order wäre nicht garantiert).
- **consequences:** App- und Shell-Logs sind formatidentisch und per Test gepinnt; Upgrade auf neuere Kotlin-Version kann auf @Serializable umstellen, der Goldenrecord-Test bleibt der Vertrag.

### D-012 — Lifecycle-Logik ohne Android-Typen: `ServerController` + Notification-Formatter (T-012)
- **date:** 2026-09-29
- **context:** T-012 verlangt eine Zustandsmaschine (Starting/Running/Stopping/Stopped/Failed) plus eine Notification, die den echten Zustand zeigt. D-010 hat bereits festgestellt: Robolectric läuft auf diesem ARM64-proot-Host nicht. Ein Controller, der `Service`, `Notification` oder `Context` anfasst, wäre also nur auf einem x86_64-CI-Host testbar — und genau die Logik, die man dort am dringendsten braucht.
- **decision:** Der gesamte Lebenszyklus liegt in `ServerController` (purer Kotlin, keine Android-Imports). Nach aussen gibt er nur `StateFlow<ServerState>` und `NotificationText(title, body, ongoing)` preis. `DroidRouteService` ist der Android-Adapter: er startet/stoppt den Controller, formatiert `NotificationText` aus `strings.xml` und baut daraus die echte `Notification`. Beide zeigen dieselbe `ServerConfig`, aus der auch `/health` liest — dadurch kann die Notification gar nicht vom Health-Endpoint abweichen.
- **alternatives:** Zustandsmaschine direkt in der `Service`-Klasse (rejected: nicht testbar, genau die Klasse, die man am wenigsten auf einem fremden Host prüfen kann); Zustand in `StateFlow<Boolean>` plus Fehlertext separat (rejected: "läuft nicht" und "läuft nicht, weil der Port belegt ist" sind für den Owner verschiedene Situationen — die Aufgabe verlangt den lesbaren Grund in der Notification); `ServerController` abhängig von `NotificationManager` (rejected: dieselbe Kopplung, nur eine Ebene tiefer).
- **consequences:** 15 Lifecycle-Tests laufen als normale JVM-Tests auf jedem Host — inklusive der Fehlerpfade (Bind-Konflikt, Factory-Fehler, Wiederanlauf nach Fehlschlag, 8 gleichzeitige Starts). Die Android-Seite bleibt dünn und enthält keine testbare Logik. Für spätere Tasks heißt das: Routing- und Port-Logik (T-013, T-019) folgen demselben Muster und bleiben auf diesem Host prüfbar.

### D-013 — Port als eigener DataStore-Store, nicht als weiteres Feld in `SettingsStore` (T-013)
- **date:** 2026-09-29
- **context:** T-013 verlangt drei Dinge: Bereichsvalidierung, Kollisionsvorschlag und „der persistierte Port überlebt einen Prozessneustart". `SettingsStore` war zu diesem Zeitpunkt ein In-Memory-`MutableStateFlow` mit einem Kommentar „temporary implementation". D-010/D-012 legen bereits fest, dass prüfbare Logik auf diesem ARM64-Host keine Android-Typen anfasst.
- **decision:** Der Port liegt in `PortSettingStore` mit injiziertem `DataStore<Preferences>`; `SettingsStore` bleibt als In-Memory-Ablage für die übrigen Skalare unberührt (Migration ist T-018). `SettingsDataStore` hält die eine prozessweite DataStore-Instanz. Validierung ist **nicht** selbstheilend: ein abgelehnter Port wird gemeldet, der gespeicherte bleibt unangetastet. `PortAllocator` bleibt ohne Android-Typen (D-012-Muster).
- **alternatives:** Port direkt in `SettingsStore` umstellen (rejected: kein Prozess-Restart-Nachweis möglich, solange der Rest In-Memory ist; und es hätte den bestehenden Robolectric-Testblock mitgezogen); zwei Ports im Service-Adapter mergen (rejected: zwei Wahrheiten über dieselbe Zahl); `preferencesDataStoreFile`-Extension (rejected: liegt im Android-only-Artefakt, erzwingt eine Abhängigkeit nur für einen Dateipfad).
- **consequences:** 38 Tests laufen als normale JVM-Tests auf jedem Host, inklusive des Restart-Nachweises (Store verwerfen, neuen über dieselbe Datei bauen, zurücklesen). Zwei Constraints, die die Verification gefunden hat und die jetzt im Code stehen: DataStore erlaubt nur eine lebende Instanz pro Datei (deshalb der Singleton), und `Preferences` kennt kein `null` (deshalb `remove`, kein Null-Value).

### D-014 — Auth-Floor als Wert im Config, Zustimmung persistiert, Adresse einmal (T-014)
- **date:** 2026-09-29
- **context:** T-014 verlangt drei Bind-Modi und die/code-erzwungene Regel „kein nicht-lokaler Bind ohne Credential". Vorher kannte `BindMode` nur LOCAL/EXTERNAL, `ServerConfig` trug ein ungenutztes `apiKey`-Feld, und die Adresse war an **zwei** Stellen gemappt (`HttpServer` und `PortAllocator.probeHost`). D-010/D-012 verlangen prüfbare Logik ohne Android-Typen; D-013 hat das DataStore-Muster für den Port gesetzt.
- **decision:** Die Matrix liegt als `BindPolicy.evaluate(ServerConfig): BindDecision` vor, ohne Android-Typen, mit `sealed interface BindDecision` statt Boolean — `if (policy.ok)` lässt sich nicht schreiben, also kann ein Startpfad den Floor nicht still ignorieren. `ServerConfig` bekommt `authMode: AuthMode` und `externalConsent: Boolean`; beide sind Teil dessen, was der Server zum Start vorgelegt bekommt, nicht UI-Zustand. `BindMode.host` ist die **einzige** Adresszuordnung (die zweite Kopie in `PortAllocator` ist entfernt). Die Zustimmung für EXTERNAL liegt in `ExternalConsentStore` (injizierte DataStore, frisch installiert immer `false`, nur durch explizite Owner-Aktion setzbar und widerrufbar) — **nicht** als Intent-Extra, weil ein Aufrufer, der Zustimmung im Intent mitgeben darf, dem Floor anything vorspielen kann. Der Service liest sie deshalb vor jedem Start aus dem Store. `ServerController.start()` prüft den Floor vor `serverFactory()` und gibt die Ablehnung an `RefusalRecorder` (Default: no-op) sowie als `ServerState.Failed(reason)` heraus.
- **alternatives:** Floor im Service/Android-Adapter (rejected: nicht prüfbar auf diesem Host, genau die Klasse, die man am wenigsten von aussen testen kann); `requireAuth()` als einzige Wahrheit ohne Konsequenz (rejected: einPredicate, das nichts verhindert); Boolean statt sealed type (rejected: ein `ok`-Boolean wird still ignoriert, und die Ablehnung mit Code und Text geht verloren); Zustimmung nur im ViewModel (rejected: überlebt den Prozesstod nicht — genau beim Sticky-Restart würde ein extern erreichbarer Port an einem Wert hängen, den es nur im Speicher gab); API_KEY-Modus ohne Key auf LOCAL zulassen (rejected: der Server wäre gestartet und hätte jede Anfrage mit 401 beantwortet, auch die des Owners — das ist ein Ausfall, kein Komfort).
- **consequences:** 24 neue JVM-Tests (Matrix 3x3, Consent-Persistenz, fünf Controller-Tests) laufen auf jedem Host; der Stand nach T-014 ist 110 grün / 67 Robolectric-Fehler, wobei die 67 exakt der D-010-Eintrag ist. Für T-015 ist die Regel bindend: das Request-Gate liest `ServerConfig.requireAuth()` und darf die Matrix **nicht** ein zweites Mal ausschreiben. Die UI-Checkbox für EXTERNAL ist Phase 07 und benutzt `ExternalConsentStore.recordConsent()`; die Prüfreihenfolge (Floor → fehlender Key → Zustimmung) ist in `BindPolicyTest` gepinnt.

### D-015 — Subagent-Dispatch in dieser Laufzeit nicht verfügbar (T-014)
- **date:** 2026-09-29
- **context:** AGENTS.md §4 und der Task verlangen mindestens zwei Skills **parallel als Subagenten** (hier `security-audit` und `testing`). Die Laufzeit, in der dieser Task ausgeführt wurde, stellt kein Subagent-Spawn-Werkzeug bereit; die Projekt-Subagenten unter `.claude/agents/` sind vorhanden, können aber nicht gestartet werden.
- **decision:** Die beiden Workstreams wurden stattdessen als getrennte, dateigetrennte Stränge ausgeführt und das ausdrücklich geloggt: **implement** (`droidroute-task-runner`; Produktionsdateien) und **verify** (`droidroute-verification` + `testing-setup`; Testdateien). Es wurde kein Subagent vorgetäuscht und keine Prüfung übersprungen.
- **alternatives:** Ein Strang allein (rejected: verstößt gegen §4 und gegen den Task); Prüfung vortäuschen (rejected: das ist genau die Lüge, die die Handbooks verbieten).
- **consequences:** Die Dateiliste je Strang war disjunkt, die Verification lief gegen die echten Kriterien und gegen reale Sockets. Was fehlt, ist die *Unabhängigkeit* der Prüfung: derselbe Kontext hat implementiert und verifiziert. Sobald eine Laufzeit mit Subagenten zur Verfügung steht, sollte T-014 einmal mit einem echten `security-audit`-Subagenten gegengelesen werden.

### D-016 — Bei Fehlschlag loggen und weiterarbeiten, nicht anhalten (Auftrag §5.1)
- **date:** 2026-10-01
- **context:** `AGENTS.md` §9 verlangt bei einem gescheiterten Kriterium, einem zweiten Umgebungsfehler oder einer ungeklärten user-sichtbaren Entscheidung **Stopp**. Die Auftragsspezifikation (`README-spec.md`) §5.1 kehrt das um: bei Problemen wird geloggt und mit dokumentiertem Fallback weitergearbeitet.
- **decision:** Die Stop-Regel gilt für diesen Auftrag nicht mehr. Konkret: ein gescheitertes Kriterium nach einem Reparaturversuch, ein zweimal auftretender Umgebungsfehler und eine Task-Datei, die sich als falsch erweist, werden in `status/ERRORS.md` protokolliert und mit benanntem Fallback übergangen — die Kette läuft weiter. Ein Auslass wird dabei als *nicht ausgeführt* gemeldet, nie als bestanden. **Einzige verbleibende Ausnahme** bleibt die ungeklärte user-sichtbare Entscheidung; die offenen Fragen aus `README-spec.md` §9 sind gebündelt und werden vor Phase 03 gestellt.
- **alternatives:** §9 unverändert anwenden (rejected: der Owner will einen langen Durchlauf, und ein einzelner ARM64-Umgebungsfehler hätte ihn nach T-005 beendet); §9 pauschal aufheben (rejected: dann verschwinden ungeklärte Entscheidungen in einer Entscheidung des Agenten).
- **consequences:** `AGENTS.md` §7 (keine Secrets, keine erfundenen URLs, keine Platzhalter, kein Abschwächen von Prüfungen) bleibt **vollständig** in Kraft — es wird nichts gelockert, was die Qualität senkt. Jede Abweichung von §9 wird hier begründet; D-016 ff. sind genau diese Begründungen. Jeder Task endet unverändert mit derselben Verifikationskette (`README-spec.md` §5.2).

### D-017 — Conscrypt 2.6.0; die Robolectric-Limitierung besteht fort und ist upstream (Auftrag §3.1)
- **date:** 2026-10-01
- **context:** `README-spec.md` §3.1 sagt voraus, die 67 scheiternden Tests seien ein reines Versionsproblem: `conscrypt-openjdk-uber:2.5.2` habe keine `linux-aarch_64`-Native, `2.6.0` schon, und danach seien 209 statt 142 Tests grün. Die Auftragsspezifikation sah dafür einen Rückfall vor, falls 2.6.0 nicht trägt.
- **decision:** Die Versionsangabe des Auftrags wurde **unabhängig gegen die Jars geprüft und war richtig** — 2.5.2 enthält nur `libconscrypt_openjdk_jni-linux-x86_64.so`, 2.6.0 zusätzlich `...-linux-aarch_64.so` (2.855.888 Bytes). 2.6.0 ist deshalb gepinnt, zusätzlich wurde der Gradle-Task `extractConscryptNative` repariert (er suchte in einem Verzeichnispräfix, das im Uber-Jar nicht vorkommt, und hat deshalb nie eine Library extrahiert). Die **Erwartung des Auftrags war falsch**: gemessen sind 159 grün / 50 rot, nicht 209 / 0.
- **alternatives:** 2.6.0 nicht übernehmen, weil die Zielzahl ausbleibt (rejected: die Änderung ist messbar eine Verbesserung — 142 → 159 grün — und behebt einen echten, von einem zweiten unabhängigen Blocker getrennten Defekt); `@Ignore` auf die 50 Tests (rejected: verstößt gegen `AGENTS.md` §7 und gegen die Regel, nichts zu schwächen, damit es grün aussieht); die Tests als grün melden und den Host nicht erwähnen (rejected: das ist genau die Lüge, die die Handbooks verbieten).
- **consequences:** Die verbleibenden 50 Fehlschläge sind **alle** `AssertionError: The Robolectric native runtime is not supported on Linux (aarch64)` aus `DefaultNativeRuntimeLoader.ensureLoaded`. Die Ursache ist *nicht* Conscrypt: `org.robolectric:nativeruntime-dist-compat` liefert in **keiner** veröffentlichten Version ein `linux/aarch64`-Binary (geprüft für 1.0.16, 1.0.18, 1.0.19 — nur linux/x86_64, mac/aarch64, mac/x86_64, win/x86_64), und der Legacy-Weg `ShadowLegacySQLiteConnection` → sqlite4java ebenfalls nicht (Robolectric bündelt linux-amd64/i386/osx/win32; auf Maven Central existiert kein `libsqlite4java-linux-arm64`). **Folge:** Die 50 DAO-Tests gelten als *nicht ausgeführt*, nicht als bestanden. `status/ERRORS.md` T-005-Eintrag trägt jetzt die korrigierte Diagnose.

### D-018 — Header und Mark bleiben handgezeichnetes SVG; generiert wird nur Illustration
- **date:** 2026-10-01
- **context:** `README.md` trug ein generiertes `hero.png` und `architecture.png`. `status/ERRORS.md` belegt, dass beide faktisch leer waren (`hero.png` zu 95,5 % leeres Schwarz, `architecture.png` ohne helle Pixel) — drei Commits lang, ungeprüft.
- **decision:** `header.svg` und `mark.svg` bleiben handgezeichnet in den Projekt-Tokens. Generiert wird ausschließlich Illustration, und nur nach Bestehen der Palette-Gate in `tools/generate_readme_assets.py`.
- **alternatives:** Generiertes Bitmap-Mark (rejected: ein 48-px-Mark muss exakt und bei jeder Grösse scharf sein — ein Diffusionsmodell liefert das nicht, und ein unscharfes Logo ist keine Verbesserung gegenüber einem präzisen); beide Bilder per Prompt nachbauen (rejected: FLUX ignorierte die dunkle Palette messbar, 77/255 statt 14/255 — ein Prompt ist eine Bitte, keine Zusage).
- **consequences:** Die beiden washed-out PNGs sind aus dem Repository entfernt. `tools/check_asset_gate.py` prüft die Gate gegen handgebaute Bilder mit exakt bekanntem Mittelwert und läuft als Teil von `check_plan_consistency.py` mit. Bildgenerierung ruht, bis `claude-media-bridge login` ausgeführt ist (D-019).

### D-019 — Bildgenerierung ruht bis zum Owner-Login; keine Platzhalter, keine Stockbilder
- **date:** 2026-10-01
- **context:** Nano Banana 2 meldet `No Google credentials found` — es fehlt ausschliesslich der interaktive `claude-media-bridge login`, den ein Agent nicht ausführen kann. Pollinations/FLUX ist erreichbar, aber rate-limited und liefert Grauschleier.
- **decision:** Keine Platzhalter, keine Stockbilder, keine erfundenen Asset-Referenzen. Die beiden unbrauchbaren PNGs wurden entfernt statt nachgebessert.
- **consequences:** Der README verweist nur noch auf Assets, die existieren und geprüft sind. Nach dem Login genügt `python3 tools/generate_readme_assets.py --force`; die Gate sagt Nein, wenn das Modell die Palette wieder ignoriert.

### D-020 — Genau ein Free-Tier-Provider-Key für Live-Tests, nur im Vault
- **date:** 2026-10-01
- **context:** Live-Verifikation gegen einen echten Provider (T-031, T-032, T-146/A2+A3) braucht einen echten Key.
- **decision:** Der Owner stellt **einen** Key bereit, Präferenz laut `docs/03-providers.md`: Bynara/NaraRouter, dann OpenRouter, dann Groq. Der Key wird nie committet, nie in Task- oder Status-Dateien wiederholt, nie in Log-Ausgaben ausgegeben und nur in `KeyVault` (AES-256-GCM) und lokaler Konfiguration abgelegt. `scripts/preflight-secrets.sh` läuft vor jedem Commit.
- **consequences:** Der Key wird zum Einsatz kommen, sobald die Provider-Schicht steht. Der Provider selektiert noch keine offene Frage (§9 der Auftragsspezifikation).

### D-021 — Client keys liegen im Store, nicht im `AuthGate`; Widerruf ist ein Query-Filter (T-016)
- **date:** 2026-10-01
- **context:** T-015s `ApiKeyVerifier` vergleicht gegen **einen** in `ServerConfig` konfigurierten Key. T-016 verlangt *named* Keys, einzeln widerrufbar, mit `lastUsed`. `status/NEXT.md` hatte die Grenze bereits benannt: die persistierte Form ist eine eigene Schicht und gehört nach `store/`, nicht in den Verifier. D-014/D-015 halten fest, dass der `AuthGate` eine reine Funktion aus Config und Header bleibt.
- **decision:** `ClientKeyService` (in `server/`) besitzt den `ClientKeyDao` (in `store/`) und ist **nicht** in den `AuthGate` eingebaut. Der Gate bleibt unberührt; die Verdrahtung des Stores in den Request-Pfad ist T-022. Widerruf ist **kein** nachträglich geprüftes Flag, sondern ein Filter in `getActive()` — ein widerrufener Row erreicht die Vergleichsschleife gar nicht, es gibt kein Fenster, in dem eine Sperrung übernommen werden müsste, und keinen Cache, der geleert werden müsste.
- **alternatives:** `AuthGate` direkt gegen den Store arbeiten lassen (rejected: D-014/D-015 explizit; und ein Store-Lookup im Request-Pfad ist die Kopplung, die der Gate gerade vermeidet); Widerruf als `isRevoked`-Flag mit Prüfung in Kotlin (rejected: eine Prüfung, die ein späterer Refactor vergessen kann, ist genau die Art Verteidigung, die man nicht haben will — die Abwesenheit im Query-Resultat ist nicht vergessbar); `delete()` statt `revoke()` (rejected: ein verschwundener Key lässt den Owner raten, ob er den Knopf gedrückt oder den Key verloren hat).
- **consequences:** 30 reine JVM-Tests laufen auf jedem Host; die 11 Room-Tests sind auf diesem ARM64-Host **nicht ausgeführt** (Robolectric-Native-Runtime, siehe D-017). `AppDatabase` geht auf Version 2 mit einer echten `MIGRATION_1_2` — `fallbackToDestructiveMigration()` hätte die neue Tabelle durch **Löschen** akzeptiert und die Provider-Keys des Owners mitgenommen. Für T-022 ist der Aufrufpunkt benannt: `ClientKeyService.verify()`.

### D-022 — Client-Key-Format: `dr_` + 32 Base62-Zeichen, SHA-256 statt KDF, Maske persistiert (T-016)
- **date:** 2026-10-01
- **context:** `docs/05-security.md` legt Präfix und Länge fest (`dr_` + 32 Zeichen, gesalzenes SHA-256, einmalige Anzeige, einzeln widerrufbar) — nicht aber das Alphabet, nicht die KDF-Frage und nicht, wie eine Key nach der Einmal-Anzeige in der Liste wiedererkannt wird.
- **decision:** Alphabet **base62** (A–Z, a–z, 0–9), also 32 × log2(62) ≈ **190 Bit**. Erzeugung mit `SecureRandom.nextInt(62)`, **nicht** mit `nextInt() % 62` — 62 teilt 2³² nicht, die ersten 36 Reste kämen häufiger. Hash bleibt **SHA-256**, kein PBKDF2/Argon2: die Eingabe ist maschinell mit ~190 Bit erzeugt, Iterationszahlen helfen nur gegen erratbare Eingaben. Die **Maske** (`first5••••last5`) wird beim Mint persistiert, weil T-102 Keys lange nach der Einmal-Anzeige in der Liste zeigt. Key-Namen mit Steuerzeichen werden abgewiesen, weil der Name in eine Logdatei geht.
- **alternatives:** Hex-Alphabet (rejected: nur 128 Bit, ohne Gegenwert — die Auswahl ist willkürlich, nicht schwächer); PBKDF2 (rejected: Kostet Request-Latenz, um ein Erraten zu verhindern, das bei 190 Bit ohnehin nicht möglich ist); Maske bei Bedarf berechnen (rejected: geht nicht, das ist genau der Punkt — es gibt kein Plaintext, aus dem man sie berechnen könnte); Steuerzeichen zulassen (rejected: ein Newline im Namen schreibt eine zweite Logzeile mit vom Benutzer gewähltem Inhalt).
- **consequences:** Die Maske ist die **einzige** persistierte Ableitung eines Secrets und offengelegt — sie nennt das in `ClientKeyEntity` und im Task-Log ausdrücklich, statt es als Detail zu verstecken. Sie ist ein Anzeigewert und **niemals** Eingabe eines Vergleichs. Krypto-Detail: das Salt steht **vor** dem Key, damit ein ungesalzener Key gleichen Textes sich vom gesalzenen unterscheidet.

### D-023 — Request-Log: Allowlist statt Schwärzung, `attempts` erst mit Routing (T-017)
- **date:** 2026-10-17
- **context:** T-017 verlangt pro Request eine Zeile mit `request_id`, Latenz, Status und Provider-Versuchen, ohne Credential im Log.
- **decision:** Nur eine Allowlist von Headern (`content-type`, `accept`, `user-agent`) wird geloggt. `Authorization` und `x-api-key` sind nicht auf der Liste, gelangen also gar nicht erst in den Record. Der `Redactor` läuft trotzdem über jedes Feld (zweite Verteidigungslinie). Der Query-String wird verworfen, weil er einen Key tragen kann. `attempts` wird weggelassen, bis Routing existiert (Phase 06). Ein erfundener Wert wäre schlimmer als ein fehlendes Feld.
- **alternatives:** Alle Header loggen und nur schwärzen (rejected: ein neues Header-Feld mit Credential wäre dann still durchgerutscht). Den Query-String loggen (rejected: Keys in Query-Strings sind üblich bei Fremd-Clients). `attempts: 0` als Platzhalter (rejected: das wäre eine falsche Aussage über den Routingpfad).
- **consequences:** Die Log-Senke in `HttpServer` ist vorerst leer (Default). Verdrahtung an `LogWriter` folgt mit dem Service-Start. Gemessene Kosten pro Record 0,13 ms (1000 Läufe, JVM), Budget 5 ms.

### D-024 — Bind- und Auth-Modus persistieren; der Service schreibt, was tatsächlich lief (T-018)
- **date:** 2026-10-17
- **context:** T-018 verlangt, dass ein Neustart nach einem Prozess-Kill Port, Bind-Modus und Auth-Modus wiederherstellt. Port und Consent lagen schon in DataStore, Bind- und Auth-Modus waren nirgends persistiert. Der Service las den Port außerdem nicht aus dem Store, sondern aus dem Intent-Extra mit Default 8787.
- **decision:** `ServerModeStore` persistiert beide Modi als Enum-Namen in einem Schreibvorgang. `StartupSnapshot.build` ist rein (JVM-testbar) und ersetzt beschädigte Werte durch sichere Defaults, jeweils mit Hinweis. Der Service schreibt Modi und Port erst nach `ServerState.Running` zurück, also nur Konfigurationen, die nachweislich gestartet sind. Die Intent-Extras für Port, Bind- und Auth-Modus entfallen: es gibt keinen externen Aufrufer, und ein Extra könnte den gespeicherten Wert still überschreiben. Consent kommt weiterhin nur aus dem Store (D-014).
- **alternatives:** Modi im Intent mitgeben (rejected: überschreibt den Neustart mit einem Default, genau das T-018 verhindern soll). Modi beim Ändern in der UI schreiben (rejected: UI ist Phase 07, und ein fehlgeschlagener Start würde einen nicht laufenden Zustand als Wahrheit speichern).
- **consequences:** Bis Phase 07 gibt es keinen UI-Pfad, der die Modi ändert; der Standard bleibt LOCAL/NONE. Provider-Wiederherstellung läuft leer (`emptySet()`), bis die Registry steht (Phase 02). Gerätetest offen, siehe `status/ERRORS.md`.

<!-- Append new decisions above this line, newest last. -->
