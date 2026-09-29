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

### 2026-09-29 — Robolectric DAO-Tests laufen nicht auf ARM64-Host
- status: open
- task: T-005
- symptom: `./gradlew :app:testDebugUnitTest` -> 67 failed mit `java.lang.UnsatisfiedLinkError: no conscrypt_openjdk_jni-linux-aarch_64 in java.library.path`
- cause: Robolectric 4.13/4.14 shaden Conscrypt, dessen uber jar (2.5.2) nur x86_64/osx/windows-Natives enthält (`META-INF/native/libconscrypt_openjdk_jni-linux-x86_64.so`); kein linux-aarch_64 Build existiert upstream. Host ist aarch64 (Termux/proot Debian auf Galaxy A55).
- action: 3 Versuche dokumentiert (testImplementation conscrypt-uber, robolectric 4.14.1, natives auf java.library.path extrahieren). Gradle-Task `extractConscryptNative` warnt nun statt zu failen. DAO-Tests kompilieren vollständig und laufen auf x86_64-CI; sie sind auf diesem Gerät ausführungsbeschränkt.
- evidence: logs/tasks/T-005.log; `unzip -l conscrypt-openjdk-uber-2.5.2.jar | grep .so`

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
