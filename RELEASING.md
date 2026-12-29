# Releasing BetterNotes (Continuous Android Signing Guide)

Android only allows an APK to **update in-place over an existing installation** when both of these hold true:

1. The **`applicationId`** (`com.betternotes.app`) stays identical.
2. Every release is signed with the **exact same permanent release keystore** AND has a strictly higher **`versionCode`**.

This repository automates both via GitHub Actions ([`.github/workflows/release.yml`](.github/workflows/release.yml)) while keeping all keys and private server URLs completely out of Git.

---

## One-Time Setup (5 Minutes)

### 1. Generate Your Permanent Release Keystore (Outside Git)

Run the helper script once on your local machine:

```bash
./scripts/generate-release-keystore.sh
```

This creates `~/.betternotes-signing/betternotes-release.jks` (`chmod 600`), prints its **SHA-256 certificate fingerprint**, and optionally writes a gitignored `keystore.properties` for local signed builds.

> **Back up `~/.betternotes-signing/betternotes-release.jks` and its password in a password manager (e.g. Bitwarden / KeePassXC / 1Password).** If this keystore is ever lost, Android will reject in-place updates for future builds.

### 2. Add GitHub Secrets & Variables

In your GitHub repository, open **Settings → Secrets and variables → Actions**:

**Repository Secrets** (required):
| Name | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Single-line Base64 of your `.jks` file: `base64 -w 0 ~/.betternotes-signing/betternotes-release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Your keystore password |
| `ANDROID_KEY_ALIAS` | `betternotes-release` |
| `ANDROID_KEY_PASSWORD` | Your key password |
| `BETTERNOTES_SYNC_URL` *(optional)* | Your default HTTPS sync server URL (baked into `BuildConfig.DEFAULT_SYNC_URL` at build time without committing it to Git) |

**Repository Variables** (strongly recommended):
| Name | Value |
|---|---|
| `ANDROID_SIGNING_CERT_SHA256` | The SHA-256 fingerprint printed by `generate-release-keystore.sh` |

When `ANDROID_SIGNING_CERT_SHA256` is set, CI verifies every built APK with `apksigner` and **aborts the release** if the signing certificate ever differs — guaranteeing continuous in-place update compatibility.

---

## Publishing Every Future Update

1. Update `version.properties` (keeps local builds aligned with your tag):
   ```properties
   VERSION_NAME=1.0.1
   VERSION_CODE=1000199
   ```
   *(Version code formula: `MAJOR * 1000000 + MINOR * 10000 + PATCH * 100 + 99`, or `+ N` for prereleases like `v1.1.0-rc.1`.)*
2. Commit and push a SemVer tag:
   ```bash
   git add version.properties
   git commit -m "chore: bump version to 1.0.1"
   git push origin main
   git tag v1.0.1
   git push origin v1.0.1
   ```
3. GitHub Actions automatically:
   - Runs all unit tests
   - Decodes the keystore outside the workspace (and deletes it immediately after)
   - Builds the R8-shrunk, V1+V2+V3 signed `BetterNotes-v1.0.1.apk` (and `.aab`)
   - Verifies the signature & SHA-256 certificate continuity with `apksigner`
   - Publishes a GitHub Release with `BetterNotes-v1.0.1.apk` and `SHA256SUMS.txt`

You can also trigger a release manually via **Actions → Release Android App → Run workflow**.

---

## Moving from Debug APK to Signed Release APK (First Time Only)

- Debug builds use `applicationIdSuffix = ".debug"` (`BetterNotes (Dev)`), so they can live side-by-side with the signed `BetterNotes` release app.
- If you previously installed an older debug APK that used `com.betternotes.app`, sync your notes to your encrypted account (or export them) first, uninstall that debug build once, and install `BetterNotes-v1.0.0.apk`. Every future release (`v1.0.1`, `v1.1.0`, `v2.0.0`, …) will update seamlessly in-place.

---

## Local Signed Release Build (Optional)

If you created gitignored `keystore.properties`:

```bash
./gradlew assembleRelease
# Output: app/build/outputs/apk/release/app-release.apk
```
