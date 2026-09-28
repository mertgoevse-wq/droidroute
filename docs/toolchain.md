# DroidRoute — Toolchain Reference

This document records the exact toolchain required to build DroidRoute, the commands to install it on the target device (Galaxy A56 running Termux + proot-Debian), and the realistic constraints observed on that hardware.

All versions are pinned per **TBC-3** in [`docs/11-tbc-resolutions.md`](../docs/11-tbc-resolutions.md). Do not change a version without a task that explicitly requires it and an entry in [`status/DECISIONS.md`](../status/DECISIONS.md).

---

## Pinned Versions

| Component | Version | Source |
|---|---|---|
| JDK | 17 (Temurin) | TBC-3 |
| Android Gradle Plugin (AGP) | 8.7.2 | TBC-3 |
| Kotlin | 2.0.20 | TBC-3 |
| Compile SDK | 35 | TBC-3 |
| Target SDK | 35 | TBC-3 |
| Min SDK | 26 | TBC-3 |
| Compose BOM | 2024.09.00 | TBC-3 |
| Ktor | 3.0.3 | TBC-3 |
| Room | 2.6.1 | TBC-3 |
| DataStore | 1.1.1 | TBC-3 |
| kotlinx.serialization | 1.7.3 | TBC-3 |
| Gradle Wrapper | 8.10.2 | Project choice |

Full version catalog: [`gradle/libs.versions.toml`](../gradle/libs.versions.toml)

---

## Installation on the Target Device (Termux + proot-Debian)

### 1. Termux Base Packages

Run inside Termux (not proot-Debian):

```bash
pkg update && pkg upgrade -y
pkg install -y openjdk-17 git proot-distro termux-api
```

- `openjdk-17` provides Temurin 17 in Termux (package name may vary; if unavailable, use proot-Debian path below).
- `proot-distro` is required for the Debian environment.
- `termux-api` enables hardware integration (battery, thermal, clipboard).

### 2. proot-Debian Environment

```bash
proot-distro install debian
proot-distro login debian -- bash
```

Inside Debian:

```bash
apt update && apt upgrade -y
apt install -y openjdk-17-jdk-headless git curl unzip wget cmake ninja-build pkg-config \
  libssl-dev zlib1g-dev libncurses5-dev libncursesw5-dev \
  python3 python3-pip python3-venv \
  android-sdk-platform-tools-common
```

**JDK verification:**

```bash
java -version
# Expected output:
# openjdk version "17.0.x" ...
# OpenJDK Runtime Environment Temurin-17 ...
```

If `openjdk-17-jdk-headless` is not available in Debian stable, use the Temurin APT repo:

```bash
apt install -y wget gpg
wget -qO - https://packages.adoptium.net/artifactory/api/gpg/key/public | gpg --dearmor > /etc/apt/trusted.gpg.d/adoptium.gpg
echo "deb https://packages.adoptium.net/artifactory/deb $(awk -F= '/^VERSION_CODENAME/{print$2}' /etc/os-release) main" > /etc/apt/sources.list.d/adoptium.list
apt update && apt install -y temurin-17-jdk
```

### 3. Android SDK (cmdline-tools)

Inside proot-Debian:

```bash
mkdir -p ~/android-sdk/cmdline-tools
cd ~/android-sdk/cmdline-tools
wget -q https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
unzip -q commandlinetools-linux-11076708_latest.zip
mv cmdline-tools latest
export ANDROID_SDK_ROOT=~/android-sdk
export PATH=$PATH:$ANDROID_SDK_ROOT/cmdline-tools/latest/bin:$ANDROID_SDK_ROOT/platform-tools
yes | sdkmanager --licenses
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools" "cmdline-tools;latest"
```

**Required SDK packages (from TBC-3):**

| Package | Purpose |
|---|---|
| `platforms;android-35` | Compile SDK 35 |
| `build-tools;35.0.0` | Build tools matching compile SDK |
| `platform-tools` | adb, fastboot |
| `cmdline-tools;latest` | sdkmanager itself |

### 4. Gradle Wrapper

The project uses the Gradle wrapper pinned to **8.10.2** ([`gradle/wrapper/gradle-wrapper.properties`](../gradle/wrapper/gradle-wrapper.properties)). No separate Gradle install is needed — `./gradlew` downloads the pinned distribution on first run.

---

## Realistic Constraints on Galaxy A56 (Exynos 1380, 8 GB RAM)

| Constraint | Observed Value | Notes |
|---|---|---|
| **Clean build time** | ~12–18 min | First build downloads Gradle + all deps; subsequent ~4–6 min |
| **Incremental build** | ~30–90 s | Depends on change scope |
| **Gradle cache size** | ~2–4 GB | `~/.gradle/caches` — plan storage accordingly |
| **Android SDK size** | ~6–8 GB | `~/android-sdk` with platforms + build-tools |
| **RAM during build** | 4–6 GB used | Close other apps; `org.gradle.jvmargs=-Xmx4g` in `gradle.properties` helps |
| **Thermal throttling** | Starts ~8 min sustained | Build in foreground; phone gets warm; consider `./gradlew --no-daemon` for single builds |
| **Battery impact** | ~15–25% per full build | Plug in for CI-like runs |
| **Storage for models** | 2–8 GB per model | `*.gguf` files for llama.cpp; see `docs/06-local-models.md` |

### Recommended `gradle.properties` for the device

```properties
# gradle.properties (create in project root)
org.gradle.jvmargs=-Xmx4g -XX:+HeapDumpOnOutOfMemoryError
org.gradle.parallel=true
org.gradle.configureondemand=true
android.nonTransitiveRClass=true
kotlin.incremental=true
```

---

## CI Environment (GitHub Actions)

The CI workflow ([`.github/workflows/build-apk.yml`](../.github/workflows/build-apk.yml)) uses:

- **Runner:** `ubuntu-latest` (2 vCPU, 7 GB RAM)
- **JDK:** Temurin 17 via `actions/setup-java@v4`
- **Android SDK:** `android-actions/setup-android@v3` with `api-level: 35`, `ndk-version: r27c`
- **Gradle:** Wrapper (8.10.2) — cached via `gradle/actions/setup-gradle@v4`
- **Cache keys:** `gradle-${{ hashFiles('**/*.gradle*', '**/gradle-wrapper.properties') }}`

Build time in CI: ~3–5 min (clean), ~1–2 min (incremental).

---

## Verification Commands

Run these to confirm the toolchain is correctly set up:

```bash
# 1. JDK version (must report 17)
java -version

# 2. Version catalog parses and has expected entries
grep -c '=' gradle/libs.versions.toml
python3 -c "import tomllib,pathlib; tomllib.loads(pathlib.Path('gradle/libs.versions.toml').read_text())"

# 3. Gradle wrapper runs
./gradlew --version

# 4. Android SDK present
$ANDROID_SDK_ROOT/cmdline-tools/latest/bin/sdkmanager --list | grep -E "android-35|build-tools;35"
```

---

## Upgrading the Toolchain

When a task requires a version change:

1. Update the version in [`gradle/libs.versions.toml`](../gradle/libs.versions.toml) and/or [`gradle/wrapper/gradle-wrapper.properties`](../gradle/wrapper/gradle-wrapper.properties).
2. Update this document.
3. Record the change in [`status/DECISIONS.md`](../status/DECISIONS.md) with the task id and reason.
4. Run the verification commands above.
5. Commit with `scripts/step-commit.sh "T-xxx: <task title>"`.

Never upgrade "just because" — every version bump must be justified by a task requirement.