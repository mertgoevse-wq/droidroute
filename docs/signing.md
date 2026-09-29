# Signing the release APK

The release job in [`.github/workflows/build-apk.yml`](../.github/workflows/build-apk.yml) refuses to run unless **all four** secrets below exist. It never publishes an unsigned or partially signed APK, and it verifies the signature with `apksigner` after assembly.

## Required repository secrets

Set these under *Settings → Secrets and variables → Actions → Repository secrets* **before** pushing the first `v*` tag:

| Secret | What it is | How to get it |
|---|---|---|
| `SIGNING_KEYSTORE_BASE64` | Your release keystore, base64-encoded (single line) | Created once locally (command below), then `base64 -w0 release.jks` |
| `SIGNING_STORE_PASSWORD` | Password of the keystore file | Chosen when creating the keystore |
| `SIGNING_KEY_ALIAS` | Alias of the signing key inside the keystore | Chosen when creating the keystore |
| `SIGNING_KEY_PASSWORD` | Password of the key itself | Chosen when creating the keystore |

## Creating the keystore (one time, on your machine)

```bash
keytool -genkeypair -v \
  -keystore release.jks \
  -alias droidroute \
  -keyalg RSA -keysize 4096 -validity 10950 \
  -storetype JKS
```

Answer the distinguished-name prompts (they end up in the certificate, not in the app). Then encode it for the secret:

```bash
base64 -w0 release.jks | pbcopy        # macOS; on Linux use xclip -selection clipboard
# or write it to a file and paste from there:
base64 -w0 release.jks > release.jks.b64
```

## Losing the keystore means losing updates

Android refuses an app update whose signature does not match the installed APK. Back the keystore and both passwords up outside this repository — a password manager or an encrypted drive, never the repo and never a commit.

## How the pipeline behaves

- **Any secret missing** → the `apk-release` job fails immediately with an explicit `::error::` naming each absent secret. No unsigned APK is built, nothing is released.
- **All secrets present** → keystore is decoded into `$RUNNER_TEMP` (never into the checkout), `keystore.properties` is written and deleted right after Gradle consumes it, the assembled APK is verified with `apksigner verify`, then checksums are attached to the GitHub release.
- **Debug builds** (`apk-debug` job) use the standard Android debug keystore and need no secrets.

## Local release build

For a local signed build, create `keystore.properties` in the repo root (git-ignored — see `.gitignore`) with the same four keys:

```properties
storeFile=/absolute/path/to/release.jks
storePassword=…
keyAlias=droidroute
keyPassword=…
```

`app/build.gradle.kts` reads it when present; CI uses the secrets path instead.
