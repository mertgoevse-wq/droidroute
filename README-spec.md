# DroidRoute — Auftrags-Spezifikation: Audit und Bau bis T-208

> Erstellt: 2026-10-01 · Stand des Projekts zum Zeitpunkt der Erstellung: T-015 abgeschlossen
> Dieses Dokument ist die Vereinbarung zwischen Owner und ausführendem Agenten. Es beschreibt,
> **was** gebaut wird und **wie** — nicht den Code selbst. Die verbindlichen Projektregeln stehen
> weiterhin in [`AGENTS.md`](AGENTS.md); dieses Dokument ändert sie nicht, es legt die Reihenfolge,
> die Reichweite und die offenen Entscheidungen fest.

---

## 1. Ausgangslage

### 1.1 Was existiert

DroidRoute ist eine Android-native AI-Gateway-App (Kotlin 2.0, Jetpack Compose, AGP 8.7, JDK 17,
minSdk 26, targetSdk 35). Sie soll auf einem Galaxy A56 einen lokalen Server betreiben, der die
drei Wire-Formate OpenAI, Anthropic und Gemini spricht, damit Coding-Agents über
`http://127.0.0.1:8787` jeden Provider erreichen.

| Bereich | Stand |
|---|---|
| Plan | 208 Task-Dateien in 18 Phasen, generiert aus `tools/plan_data/` |
| Erledigt | **15 / 208** (T-001 … T-015) |
| Nächster Task | **T-016** — Client-API-Key-Erzeugung, Hashing, Revocation |
| Code | 63 Kotlin-Dateien, ~8.265 Zeilen |
| Tests | ~3.712 Zeilen, 209 Tests |
| Dokumentation | 17 `docs/`, 9 `handbooks/`, generiertes `status/`-Set |
| CI | `build-apk.yml` (assembleDebug), `repo-hygiene.yml` (Plan-, Link-, Skill-, Design-Gates) |
| Tooling | 117 globale Skills, 6 Projekt-Skills, 123 Plugins, 1 MCP-Server |

### 1.2 Was funktioniert

Phasen 00 und 01 sind im Kern fertig und verifiziert:

- **T-011** Ktor-Server (CIO-Engine) mit `/health`
- **T-012** Vordergrund-Service ↔ Server-Verdrahtung mit echten Lifecycle-Zuständen
- **T-013** Konfigurierbarer Port, Standard 8787, Kollisionserkennung
- **T-014** Drei Bind-Modi mit erzwungenem Auth-Floor — nicht-lokal ohne Credential startet nicht
- **T-015** Auth-Gate vor jeder Route, 401 im Dialekt der aufgerufenen Surface
- **T-005 … T-008** Room + DataStore, Key-Vault (AES-256-GCM, Keystore), Log-Writer mit Redactor

Der Security-Kern steht damit. Was fehlt, ist alles, was zwischen `POST /v1/chat/completions`
und einer echten Antwort steht: Provider, Protokolle, Router, UI.

### 1.3 Was nicht existiert

Keine Provider-Anbindung. Keine Wire-Protokolle. Kein Routing. Keine UI über die Theme-Dateien
hinaus (301 Zeilen `Tokens.kt`/`Theme.kt`/`Type.kt`/`Color.kt`, kein einziger Screen). Keine
lokalen Modelle. Kein MCP. **Die App ist derzeit eine Server-Bibliothek ohne Bedienoberfläche.**

### 1.4 Bekannte offene Punkte aus `status/ERRORS.md`

| Punkt | Status | Wirkung |
|---|---|---|
| 67 Robolectric-Tests scheitern an fehlender ARM64-Native-Library | accepted-risk | Siehe §3.1 — **wird behoben** |
| kapt: `Could not load module <Error module>` bei `ArrayDeque<T>(capacity)` | workaround | Konstrukt vermeiden |
| Zeitmessungen messen den Host statt den Code | accepted-risk | Paired-Sampling verwenden |
| Bildgenerierung: Nano Banana ohne OAuth, FLUX liefert Grauschleier | open | Siehe §3.4 — vorerst ignoriert |
| `tools/aapt2-aarch64/` war ungitignored, 65 MB | behoben in T-015 | — |

---

## 2. Ziele und Erfolgskriterium

### 2.1 Primärziel

Eine App, die **tatsächlich funktioniert**: ein Agent spricht über `http://127.0.0.1:8787` mit
DroidRoute, DroidRoute spricht mit einem echten Provider, und der Nutzer sieht im Dashboard, was
passiert, wie viel es kostet und welcher Key verbraucht wurde.

### 2.2 Was "fertig" bedeutet

Alle **208 Tasks** sind abgearbeitet, jede mit eigenem Commit, Log und bestandener Verifikation.
Kein Task wird übersprungen, keine Prüfung abgeschwächt.

### 2.3 Definition of Done

Verbindlich ist [`docs/10-acceptance.md`](docs/10-acceptance.md) mit den Kriterien **A1–A19**.
Jedes Kriterium nennt, wie es belegt wird. Die fünf wichtigsten für dieses Vorhaben:

| # | Kriterium |
|---|---|
| **A1** | App läuft auf dem A56, Server startet mit Benachrichtigung, Port konfigurierbar |
| **A2** | Claude Code und Freebuff funktionieren über localhost ohne Zusatzkonfiguration |
| **A3** | Alle Tier-1-Provider plus die benannten Extras sind auswählbar |
| **A5** | Failover und Key-Rotation sind nachweisbar — 401/429 führt zum nächsten Key |
| **A6** | Dashboard zeigt Tokens, Nutzung, Fehler und Latenz, verifiziert gegen `/v1/usage` |

---

## 3. Technische Entscheidungen

### 3.1 Conscrypt auf 2.6.0 umstellen — die 67 laufenden Tests zurückgewinnen

**Befund.** Die 67 scheiternden Tests sind keine echten Defekte. Robolectric lädt Conscrypt, und
die im Projekt gepinnte Version **2.5.2 enthält keine `linux-aarch_64`-Native-Library** — nur
x86_64, Windows und macOS. Deshalb `UnsatisfiedLinkError`.

**Verifiziert:**

```
conscrypt-openjdk-uber 2.5.2  →  META-INF/native/libconscrypt_openjdk_jni-linux-x86_64.so
                                  (kein aarch64)
conscrypt-openjdk-uber 2.6.0  →  META-INF/native/libconscrypt_openjdk_jni-linux-aarch_64.so  ✅
                                  (2.855.888 Bytes, gültiges ELF 64-bit LSB)
```

**Massnahme.** `app/build.gradle.kts` und `gradle/libs.versions.toml` auf 2.6.0 umstellen, dann
`./gradlew :app:testDebugUnitTest` und prüfen, ob die 67 Fehler verschwunden sind.

**Erwartung.** 209 statt 142 grüne Tests, `D-010` in `status/ERRORS.md` wird geschlossen.

**Rückfall.** Wenn 2.6.0 auf diesem Host nicht trägt, wird der Stand zurückgerollt, 2.5.2 bleibt
gepinnt, und der Punkt geht als `accepted-risk` zurück in `status/ERRORS.md` — mit der dann
belegten Begründung, nicht mit der alten Vermutung. Die DAO-Tests bleiben in diesem Fall als
bekannte Lücke dokumentiert, **nicht** stillschweigend übersprungen.

Der bestehende `extractConscryptNative`-Block in `build.gradle.kts` (Z. 16–35) bleibt erhalten: er
sucht bereits nach `native-conscrypt-openjdk/linux-aarch_64/` und funktioniert mit 2.6.0
unverändert.

### 3.2 Adb-Gerätetests: Einrichtung beim nächsten Build

**Befund.** `adb` ist installiert (`~/Android/Sdk/platform-tools/adb`), aber `adb devices` zeigt
**kein Gerät**. `local.properties` ist leer. Auf diesem proot-Host gibt es kein `/dev/bus/usb`.

**Vorgehen.** Der Owner verbindet das Galaxy A56 per USB-C-Kabel. Sobald `adb devices` ein
Gerät zeigt, läuft für die restlichen Phasen:

```bash
adb devices                                    # Gerät erkennen
./gradlew :app:installDebug                    # APK installieren
adb shell am start -a com.droidroute.app/.MainActivity
adb logcat -s droidroute:*                      # App-Logs
```

**Bis dahin** laufen alle Kriterien auf JVM-Ebene. Jedes Kriterium, das ein Gerät braucht, wird
als solche markiert (`device: required`) und in `logs/tasks/T-0xx.log` begründet übersprungen —
**nicht** als bestanden gemeldet. Das ist die bestehende Regel aus `status/NEXT.md` zum T-012-adb-Eintrag
und gilt fort.

**Falls das Kabel nicht praktikabel ist:** Der APK-Transfer per Datei und manuelle Installation
ist der Rückfall. Ein Debug-APK wird ohnehin regelmäßig gebaut, damit der Owner testen kann.

### 3.3 Reihenfolge: Planreihenfolge, mit Audit davor

Der Nutzer will **alles der Reihe nach**. Konkret:

```
Phase 00  Foundation          T-001…T-010   ✅ fertig
Phase 01  Core server         T-011…T-023   🔨 5/13 → ab T-016
Phase 02  Provider framework  T-024…T-036
Phase 03  Provider catalog    T-037…T-054
Phase 04  Accounts & OAuth    T-055…T-065
Phase 05  Wire protocols      T-066…T-078
Phase 06  Routing             T-079…T-090
Phase 07  UI                  T-091…T-106
Phase 08  Local models        T-107…T-117
Phase 09  MCP & plugins       T-118…T-126
Phase 10  Logging & handover  T-127…T-135
Phase 11  Delivery            T-136…T-147   ← Acceptance-Run A1–A19
Phase 12  OmniRoute parity    T-148…T-166
Phase 13  Competitive edge    T-167…T-184
Phase 14  Design audit        T-185…T-190
Phase 15  Security audit      T-191…T-196
Phase 16  Visual evidence     T-197…T-202
Phase 17  One-tap access      T-203…T-208
```

**Die UI wird nicht vorgezogen.** Phase 07 kommt nach dem Routing, wie im Plan. Grund: eine UI,
die auf nicht existierende Provider- und Routing-Logik zielt, wird zwangsläufig zweimal gebaut.
Der Owner sieht die App ab T-091 — dann ist aber die Logik darunter fertig.

### 3.4 Bilder: vorerst ausgesetzt

**Befund.** `claude-media-bridge` ist installiert und **aktuell** (v2.1.0, identisch zu
`github.com/mertgoevse-wq/claude-media-bridge` HEAD). Es fehlt ausschließlich das Credential aus
dem interaktiven `claude-media-bridge login`, den ein Agent nicht ausführen kann.

- **Nano Banana 2 (Google):** `No Google credentials found` — blockiert bis der Owner sich einloggt
- **Pollinations/FLUX:** erreichbar, aber rate-limited (HTTP 429) und liefert bei explizit
  "almost pure black background" eine mittlere Luminanz von **77/255** statt der geforderten 14/255

**Entscheidung.** Wie vom Nutzer entschieden: **Bilder vorerst auslassen.** Keine Stockbilder,
keine nachgebauten Platzhalter, keine erfundenen Asset-Referenzen.

**Vorbereitet für später.** `tools/generate_readme_assets.py` hat jetzt eine **Palette-Gate**:
eine generierte Datei, deren mittlere Luminanz über 40/255 liegt, wird gelöscht statt committet.
`tools/check_asset_gate.py` testet das Gate gegen handgebaute Bilder mit exakt bekanntem
Mittelwert und läuft als Teil von `check_plan_consistency.py` mit. Die Gate liest PNG nur mit der
Standardbibliothek (zlib + die fünf PNG-Filter), damit sie auch auf diesem PEP-668-Host läuft.

**Sobald der Owner `claude-media-bridge login` ausgeführt hat:**

```bash
python3 tools/generate_readme_assets.py --force
```

Header und Mark bleiben **handgezeichnetes SVG** — vom Nutzer so entschieden und sachlich richtig:
ein 48-px-Mark muss exakt und bei jeder Größe scharf sein. Ein Diffusionsmodell liefert das nicht,
und ein unscharfes Logo ist keine Verbesserung gegenüber einem präzisen.

### 3.5 Live-Key: ein Free-Tier-Provider

Der Owner stellt **einen** Key für einen Free-Tier-Provider bereit. Kandidaten laut
[`docs/03-providers.md`](docs/03-providers.md), in dieser Präferenz:

1. **Bynara / NaraRouter** — `https://router.bynara.id/v1`, OpenAI-kompatibel, ~7M Tokens/Tag
2. **OpenRouter** — bekannte, stabile API
3. **Groq** — sehr niedrige Latenz, einfache Fehlerbilder

**Regeln, ohne Ausnahme:**

- Der Key wird **niemals** committet. `scripts/preflight-secrets.sh` läuft vor jedem Commit.
- Er wird nur in die Vault-Struktur (`KeyVault`, AES-256-GCM) und in lokale Konfiguration.
- Er wird in Log-Ausgaben nie ausgegeben — der `Redactor` aus T-008 fängt ihn ab.
- Er wird nicht in Task-Dateien, Status-Dateien oder in Chat-Antworten wiederholt.

**Wann er zum Einsatz kommt:** T-031 (Key-Validierung) und T-032 (Health-Probe) gegen einen echten
Endpunkt, danach T-146 (Acceptance-Run) für A2 und A3. Bis dahin wird gegen Mock-Server und
Fixtures gebaut.

---

## 4. Audit-Regel für die bestehenden 15 Tasks

Der Nutzer will: **übernommen, was da ist, anpassen, was nicht wirklich ist.**

**Regel.** Jede abgeschlossene Task wird gegen ihre eigenen *Acceptance criteria* geprüft, nicht
gegen das, was im Log behauptet wurde. Konkret:

1. Task-Datei lesen, *Acceptance criteria* extrahieren
2. Den Code und die Tests gegen jedes Kriterium prüfen
3. Jedes Kriterium: **erfüllt** / **nicht erfüllt** / **nicht prüfbar** (mit Grund)

**Was passiert danach:**

| Ergebnis | Maßnahme |
|---|---|
| Alle Kriterien erfüllt, Tests grün | unverändert lassen |
| Kriterium nicht erfüllt | Reparatur-Task anlegen, nicht stillschweigend flicken |
| Kriterium nicht prüfbar (Gerät nötig) | als `device: required` markieren, offen lassen |
| Architektur widerspricht einer Entscheidung D-001…D-015 | **nicht** umbauen — in `status/DECISIONS.md` als offene Frage notieren und den Owner fragen |

**Ausdrücklich nicht erlaubt:** umgebaute Code-Basis. Die bestehenden 8.265 Zeilen tragen; sie
wurden gegen die eigenen Kriterien verifiziert (209 Tests, 142 grün, 67 mit bekannter Ursache).
Ein Umbau wäre ein Feature ohne Bug, und der Nutzer hat ausdrücklich entschieden, nichts
umzubauen, was trägt.

**Bereits im Rahmen von T-015 gefixt** (drei echte Defekte, die der Audit aufgedeckt hat):
- `finish()` war als Application-Import statt als PipelineContext-Member eingebunden
- `Cause.MISSING` und `Cause.INVALID` fielen bei falschem Authorization-Schema zusammen
- Die nativen Endpoints `/v1/usage`, `/v1/providers`, `/v1/routing`, `/v1/search` wurden der
  OpenAI-Surface zugeschlagen, obwohl `docs/02-protocols.md` sie als nativ führt

---

## 5. Arbeitsweise pro Task

Unverändert aus [`AGENTS.md`](AGENTS.md) — hier zur Erinnerung, nicht als Änderung:

1. Task-Datei vollständig lesen, inklusive *Depends on* und *Acceptance criteria*
2. Abhängigkeiten anhand der Artefakte prüfen, nicht anhand einer Checkbox
3. Mindestens zwei Skills parallel als Subagenten
4. Integrieren, Konflikte bewusst auflösen
5. Verifikationsbefehle **wörtlich** ausführen
6. `scripts/log-step.sh` nach jedem Schritt
7. Bei Erfolg: `status/PROGRESS.md` + `status/NEXT.md` + ein Commit
8. Bei Fehlschlag: ein ehrlicher Reparaturversuch, dann `status/ERRORS.md` und Kette anhalten

### 5.1 Abweichung von der Stop-Regel

Der Nutzer hat entschieden: **bei Problemen loggen und weiterarbeiten, nicht anhalten.**

Konkret heisst das:

| `AGENTS.md` §9 Stop-Grund | Behandlung in diesem Auftrag |
|---|---|
| Kriterium scheitert nach einem Reparaturversuch | `status/ERRORS.md` + dokumentierter Fallback + weiter |
| Ungeklärte user-sichtbare Entscheidung | **Fragen** — das ist die eine Ausnahme, die bleibt |
| Umgebungsfehler zum zweiten Mal | `status/ERRORS.md` + weiter, mit begründeter Workaround-Strategie |
| Provider-Doku nicht erreichbar | Auf Fixture/Mock umstellen, **nie** URL oder Modell erfinden |
| Task selbst ist falsch | Task-Datei fixen, Grund loggen, weiter |

Das ist bewusste Abweichung von §9 und wird als **D-016** festgehalten (siehe §8). §7
(Verbotene: keine Secrets, keine erfundenen URLs, keine Platzhalter, kein Abschwächen von Prüfungen)
bleibt **vollständig in Kraft**. Es wird nichts gelockert, was die Qualität senkt — nur nicht mehr
angehalten.

### 5.2 Jeder Task endet mit

```bash
./gradlew :app:testDebugUnitTest        # Regression: 209 Tests, 0 neue Fehler
python3 tools/check_plan_consistency.py
python3 tools/check_design_slop.py      # bei UI-Tasks
scripts/preflight-secrets.sh
scripts/step-commit.sh "T-0xx: <task title>"
```

Die Regression-Regel aus `docs/10-acceptance.md` gilt: Ein Task, der eine vorher bestandene Prüfung
bricht, ist nicht fertig.

---

## 6. Bekannte Fallen auf diesem Host

Aus T-015 gewonnen. Diese Liste wächst mit jedem Task, der Neues stolpert.

| Falle | Erkennungszeichen | Umgang |
|---|---|---|
| **kapt ohne Zeilennummer** | `e: Could not load module <Error module>` | Verdächtige Kotlin-Konstrukte einzeln ändern. `ArrayDeque<T>(capacity)` löst es aus — immer `ArrayDeque<T>()` verwenden. Daemon-Neustart bringt nichts. |
| **Zeitmessung misst den Host** | Flaky Timing-Tests, Werte um Faktor 100 daneben | **Paired sampling**: abwechselnd gegen einen unveränderten Referenzzustand messen, Differenz der Summen vergleichen. Nie gegen eine absolute Schwelle. |
| **Falsche Einheit im Test** | Wert ist exakt ~1000× zu groß | Nanosekunden durch Iterationen **und** durch 1000 teilen. Gegen unabhängige Messung halten. |
| **Speicher-Druck** | `free -m` zeigt < 300 MB frei, Daemons sterben | `./gradlew --stop` vor langen Läufen. `gradle.properties` cappt JVM auf 1024 MB und Workers auf 2. |
| **Pillow nicht installierbar** | PEP 668 | Standardbibliothek nutzen (zlib für PNG). |
| **Robolectric 67 Fehler** | `UnsatisfiedLinkError: conscrypt_openjdk_jni-linux-aarch_64` | Siehe §3.1 — 2.6.0 hat die Library. |

Zusätzlich: `tools/aapt2-aarch64/` ist **wichtig**. Ohne dieses auf dem ARM64-proot-Host baut
AGP nicht, weil das x86_64-`aapt2` keine passende ELF-Interpreter hat. Das Verzeichnis ist über
`.gitignore` ausgenommen und muss auf diesem Host weiterhin existieren.

---

## 7. Risiken

| Risiko | Wahrscheinlichkeit | Auswirkung | Gegenmassnahme |
|---|---|---|---|
| 208 Tasks sind Wochen Arbeit in einem Durchlauf nicht zu schaffen | **hoch** | Der Durchlauf endet vorzeitig | Ehrlicher Zwischenstand nach jeder Phase in `status/PROGRESS.md`. Der Chain ist per Design resumierbar — genau dafür existiert er. Kein Task wird halbfertig committet. |
| 67 Tests bleiben grün-frei (Fallback §3.1) | mittel | Gate verliert Abdeckung | Als `accepted-risk` dokumentiert, nicht übersprungen. DAO-Logik zusätzlich durch Instrumented Tests auf dem Gerät abgesichert, sobald adb da ist. |
| Provider-Doku nicht erreichbar (AGENTS.md §7) | mittel | Adapter gegen Falsches gebaut | Fixtures aus `docs/02-protocols.md`, Punkt als ungeklärt stoppen, **nie** URL erfinden |
| Gerätetests fallen aus (kein Kabel) | mittel | A1, A3, A7, A15 nicht belegbar | Als `device: required` markiert; APK wird trotzdem gebaut und zur manuellen Installation bereitgestellt |
| UI-Audit (Phase 14/16) braucht echte Screenshots | mittel | A16, A18 nicht vollständig belegbar | Token- und Kontrastprüfung laufen ohne Gerät; Screenshot-Matrix wird vorbereitet und als Geräte-Arbeit markiert |
| Free-Tier-Key wird versehentlich committet | **niedrig** | Sicherheitsvorfall | Preflight vor jedem Commit, Key nur im Vault, Redactor im Log-Pfad. `AGENTS.md` §7 bleibt bindend. |
| Design-Gate wird "passend gemacht" statt eingehalten | niedrig | Slop in der App | `check_design_slop.py --self-test` läuft mit und beweist, dass der Gate noch beißt |

---

## 8. Festzuhaltende Entscheidungen

Beim Umsetzen in [`status/DECISIONS.md`](status/DECISIONS.md) als **D-016 ff.** eintragen:

| Id | Entscheidung |
|---|---|
| **D-016** | Stop-Verhalten geändert: bei Fehlschlag wird geloggt und mit dokumentiertem Fallback weitergearbeitet, statt anzuhalten. Ausnahme bleibt die ungeklärte user-sichtbare Entscheidung. §7 (Verbotene) unverändert. |
| **D-017** | Conscrypt 2.5.2 → 2.6.0, um die fehlende `linux-aarch_64`-Native zu erhalten und die 67 Robolectric-Tests lauffähig zu machen. |
| **D-018** | Header und Mark bleiben handgezeichnetes SVG; generiert wird nur Illustration. Begründung: ein 48-px-Mark muss exakt und skalierbar scharf sein. |
| **D-019** | Bildgenerierung ruht, bis der Owner `claude-media-bridge login` ausgeführt hat. Bis dahin keine Platzhalter, keine Stockbilder. |
| **D-020** | Genau **ein** Free-Tier-Provider-Key für Live-Tests; nie im Repository, nur im Vault. |

---

## 9. Offene Fragen an den Owner

Diese Punkte kann der Agent nicht selbst entscheiden. Sie werden gebündelt gestellt, nicht
einzeln pro Task.

1. **Provider-Reihenfolge in Phase 03** — `docs/03-providers.md` führt 16 Tier-1-Provider. Der Plan
   baut sie in einer festen Reihenfolge. Soll die Reihenfolge der Nutzerpriorität folgen
   (Bynara zuerst) oder der Planreihenfolge?
2. **Local Models (Phase 08)** — D-008 sagt: llama.cpp läuft out-of-process in Termux, nicht
   eingebettet. Auf dem Galaxy A56 ist RAM knapp. Soll Phase 08 erst nach dem Acceptance-Run in
   Phase 11 kommen, damit A1–A6 nicht von einer möglicherweise zu schweren Phase blockiert wird?
3. **Screenshot-Matrix in Phase 16** — braucht ein echtes Gerät. Soll sie vorbereitet aber als
   offen markiert werden, oder erst angefasst, wenn adb steht?
4. **Free-Tier-Key: welcher Provider?** Siehe §3.5. Bynara ist laut Doku die Nutzerpriorität.

---

## 10. Definition of Done für diesen Auftrag

- [ ] Alle 208 Tasks abgearbeitet, jeder mit eigenem Commit und Log
- [ ] `docs/10-acceptance.md` A1–A19 belegt, jede nicht belegbare Zelle mit Grund markiert
- [ ] `./gradlew :app:testDebugUnitTest` grün **ohne** neue Fehler gegenüber dem Ausgangsstand
- [ ] `python3 tools/check_plan_consistency.py` sagt „plan is consistent"
- [ ] `python3 tools/check_design_slop.py` sauber, `--self-test` bestanden
- [ ] `scripts/preflight-secrets.sh` sauber
- [ ] `git status` sauber, `main` gepusht, kein Force-Push
- [ ] Ein frischer Agent kann aus `status/` allein einen Task zu Ende bringen (A10)
- [ ] Jede Abweichung von dieser Spezifikation ist in `status/DECISIONS.md` begründet

---

## Anhang A — Referenzen

| Frage | Datei |
|---|---|
| Was gebaut wird und warum | [`docs/00-overview.md`](docs/00-overview.md), [`docs/droidroute-spec.md`](docs/droidroute-spec.md) |
| Aufbau | [`docs/01-architecture.md`](docs/01-architecture.md) |
| Wire-Formate | [`docs/02-protocols.md`](docs/02-protocols.md) |
| Provider und wie man einen ergänzt | [`docs/03-providers.md`](docs/03-providers.md) |
| Routing | [`docs/04-routing.md`](docs/04-routing.md) |
| Secrets und Zugriffskontrolle | [`docs/05-security.md`](docs/05-security.md) |
| Lokale Modelle | [`docs/06-local-models.md`](docs/06-local-models.md) |
| MCP und Plugins | [`docs/07-mcp-plugins.md`](docs/07-mcp-plugins.md) |
| Build-Prozess | [`docs/08-workflow.md`](docs/08-workflow.md) |
| Build und Release | [`docs/09-build-and-release.md`](docs/09-build-and-release.md) |
| Definition of Done | [`docs/10-acceptance.md`](docs/10-acceptance.md) |
| Beschlossene offene Fragen | [`docs/11-tbc-resolutions.md`](docs/11-tbc-resolutions.md) |
| OmniRoute-Parität und Extras | [`docs/12-omniroute-parity.md`](docs/12-omniroute-parity.md) |
| Wettbewerb und Unterschiede | [`docs/13-competitive-landscape.md`](docs/13-competitive-landscape.md) |
| Design-System | [`docs/14-design-system.md`](docs/14-design-system.md) |
| Begriffe auf Deutsch | [`docs/glossary-de.md`](docs/glossary-de.md) |
