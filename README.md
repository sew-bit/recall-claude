# Recall

Offline review reminders on a fixed ladder (R1–R5: +1, +4, +9, +18, +35 days). Android 13+, single user, no account.

Product rules are in [SPEC.md](SPEC.md). [ARCHITECTURE.md](ARCHITECTURE.md) holds the Phase 1–12 contracts.

## Back up first

The database lives only on the phone and is excluded from Android backup. **Uninstalling the app deletes it.**

In the app: gear icon → **Save JSON**. Keep the file somewhere off the phone too. The CSV export is for reading elsewhere and cannot be imported.

## Signing key (one-time setup)

Android only installs an update over an app signed with the same key. Without a fixed key, every CI run signs with a new one.

1. Create the key on your own computer (needs a JDK). Choose a strong password at the prompt.

   ```
   keytool -genkeypair -storetype PKCS12 -keystore recall.p12 -alias recall -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Recall"
   ```

2. Encode it as one line of text.

   ```
   Linux:    base64 -w0 recall.p12 > recall.p12.b64
   macOS:    base64 -i recall.p12 -o recall.p12.b64
   Windows:  [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\recall.p12")) | Set-Content -Encoding ascii recall.p12.b64
   ```

3. In GitHub: **Settings → Secrets and variables → Actions → New repository secret**. Add:

   | Name | Value |
   |---|---|
   | `RECALL_KEYSTORE_BASE64` | contents of `recall.p12.b64` |
   | `RECALL_KEYSTORE_PASSWORD` | the password from step 1 |

4. Store `recall.p12` and the password somewhere safe, then delete `recall.p12.b64`. If the key is lost, the next install needs an uninstall again. Never commit either file.

The alias must stay `recall`.

## Build

**CI** runs on pull requests and on pushes to `main`: unit tests, then a debug APK. Open the run under **Actions** and download the artifact.

- `recall-debug.apk`: signed with your key.
- `recall-debug-UNSTABLE-KEY.apk`: no secret was available; do not install it over your real copy.

**Local** (JDK 17, Android SDK 34, Gradle 8.11.1; there is no wrapper):

```
gradle testDebugUnitTest
gradle assembleDebug
```

To sign a local build with the same key, set `RECALL_KEYSTORE_FILE` (absolute path to `recall.p12`) and `RECALL_KEYSTORE_PASSWORD` first. The APK is at `app/build/outputs/apk/debug/recall-debug.apk`.

## Upgrading to database version 4

A version 2 or 3 database is migrated in place; no topic or history row is deleted. A topic that has subtopics loses its own dates. Save JSON first anyway. Backups made by this build cannot be imported by older builds.

“Draft” is now shown as **Started**: a topic that has not had Day 0 yet. The stored data did not change for the rename.

## Upgrading from a build without Started items (database version 1)

The database layout changed and old data is **not** carried over: the first launch starts empty. Save JSON first if you might want it back, then import it.

## Install

Unzip the downloaded artifact, open the APK on the phone, and allow installation from that app when asked.

**Moving from an older, throwaway-signed build (once):**

1. Save JSON from the installed app and check the file exists.
2. Uninstall Recall.
3. Install the new `recall-debug.apk`.
4. Restore (below).

Later builds signed with the same key install straight over the old one.

## Restore

Gear icon → **Import JSON** → pick the backup → **Replace**. Import replaces all data; a malformed file changes nothing.

Backups from schema 1 still import: every subtopic becomes an ordinary topic and every quick item a Quick reading, with its schedule and history.

After a fresh install, allow notifications again and re-check the ColorOS battery setting (Settings screen).

## Layout

```
app/src/main/java/com/recall/app/
  scheduler/   ladder and due rules (pure Kotlin)
  data/        Room, Repository, stats calculation
  work/        daily digest, weekly backup reminder
  export/      JSON and CSV
  ui/          Compose screens
app/src/test/  JVM unit tests
```
