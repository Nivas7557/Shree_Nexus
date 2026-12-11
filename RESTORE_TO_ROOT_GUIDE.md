# ShreeNexus TV — Restore Android Project to Root Folder Guide

This repository currently uses a **dual-folder layout** so Google AI Studio can run a lightweight TypeScript + Vite dummy preview at the root (preventing dev-server auto-errors) while your **100% Native Kotlin + Jetpack Compose Android project** lives safely inside `android/` and builds cleanly via GitHub Actions.

Whenever you want to return to a **100% pure Android-at-root GitHub repository** with zero web/preview stub files, follow these exact steps (or paste the 1-line AI prompt at the bottom).

---

## Current Folder Layout

- **Root (`/`)** — AI Studio dummy TypeScript + Vite preview stub (`index.html`, `package.json`, `package-lock.json`, `vite.config.ts`, `tsconfig.json`, `src/`, `node_modules/`, `.env.example`, `RESTORE_TO_ROOT_GUIDE.md`)
- **`android/`** — Complete Native Android Kotlin + Jetpack Compose project (`app/`, `gradle/`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradlew`, `debug.keystore.base64`)
- **`.github/workflows/build-apk.yml`** — Currently configured to build from `android/`

---

## Step 1 — Delete All Dummy Preview Files at Root

Delete these files and folders from the repository root:

- `index.html`
- `package.json`
- `package-lock.json`
- `vite.config.ts`
- `tsconfig.json`
- `src/`
- `node_modules/` (if present locally)
- `dist/` (if present locally)
- `.env.example` (preview stub flag file)
- `RESTORE_TO_ROOT_GUIDE.md` (this guide file, once finished)

> **Keep untouched:** `.github/`, `README.md`, `transcoder-server/`, `.gitignore`, `android/`

---

## Step 2 — Move All Android Files from `android/` Back to Root

Move everything inside `android/` up to the repository root, then delete the empty `android/` folder:

- `android/app/` -> `app/`
- `android/gradle/` -> `gradle/`
- `android/build.gradle.kts` -> `build.gradle.kts`
- `android/settings.gradle.kts` -> `settings.gradle.kts`
- `android/gradle.properties` -> `gradle.properties`
- `android/gradlew` -> `gradlew`
- `android/debug.keystore.base64` -> `debug.keystore.base64` (if tracked)
- *(Ignore/delete local build caches if present: `android/.gradle/`, `android/.kotlin/`, `android/build/`, `android/app/build/`, `android/debug.keystore`)*

### One-Shot Shell Commands (Steps 1 & 2 Combined)

Run from the repository root:

```bash
# 1. Remove AI Studio dummy web/TypeScript preview files
rm -rf index.html package.json package-lock.json vite.config.ts tsconfig.json src node_modules dist .env.example

# 2. Clean any local Gradle caches inside android/ before moving
rm -rf android/.gradle android/.kotlin android/build android/app/build

# 3. Move Android project back to root
mv android/app android/gradle android/build.gradle.kts android/settings.gradle.kts android/gradle.properties android/gradlew .
[ -f android/debug.keystore.base64 ] && mv android/debug.keystore.base64 .
[ -f android/debug.keystore ] && mv android/debug.keystore .
rmdir android 2>/dev/null || rm -rf android
```

---

## Step 3 — Revert the Exact 4 Lines in `.github/workflows/build-apk.yml`

Open `.github/workflows/build-apk.yml` and revert **only these 4 locations** back to root paths:

### 1. `Get IST Time, Date & App Version` step (line ~159)
- **Change from:**
  ```yaml
  PROP_NUM=$(grep -E '^NEXUS_BUILD_NUMBER=' android/gradle.properties | cut -d'=' -f2 | tr -d '[:space:]' || echo "1")
  ```
- **Change back to:**
  ```yaml
  PROP_NUM=$(grep -E '^NEXUS_BUILD_NUMBER=' gradle.properties | cut -d'=' -f2 | tr -d '[:space:]' || echo "1")
  ```

### 2. `Build Fast Release APK` step (lines ~177–179)
- **Remove the `working-directory: android` line:**
  ```yaml
      - name: Build Fast Release APK
        run: gradle assembleRelease -PNEXUS_BUILD_NUMBER=${{ steps.meta.outputs.code }} --build-cache --parallel --no-daemon --stacktrace
  ```

### 3. `Verify and Parse Generated APK` step (line ~186)
- **Change from:**
  ```yaml
  RELEASE_DIR="android/app/build/outputs/apk/release"
  ```
- **Change back to:**
  ```yaml
  RELEASE_DIR="app/build/outputs/apk/release"
  ```

### 4. `Upload Release APK Artifact` step (line ~339)
- **Change from:**
  ```yaml
  path: android/app/build/outputs/apk/release/*.apk
  ```
- **Change back to:**
  ```yaml
  path: app/build/outputs/apk/release/*.apk
  ```

---

## Step 4 — Clean Up `.gitignore`

Replace `.gitignore` at the repository root with this clean Android-only `.gitignore`:

```gitignore
# Gradle / Android build outputs
.gradle/
.kotlin/
.build-outputs/
build/
app/build/
local.properties
*.iml
.idea/
debug.keystore
```

*(Note: Keep `debug.keystore.base64` only if you want it; `debug.keystore` itself is generated locally.)*

---

## Step 5 — Verify Everything Works

1. Delete `RESTORE_TO_ROOT_GUIDE.md` once done.
2. Run a quick local check (optional):
   ```bash
   ./gradlew assembleDebug
   ```
3. Commit and push to `main` — `.github/workflows/build-apk.yml` will automatically build, sign, verify, rotate, and upload the release APK just like the original repo.

---

## Optional: 1-Line Prompt to Restore Automatically via AI

If you ever want an AI coding assistant to do all of the above automatically, just say:

> *"Follow `RESTORE_TO_ROOT_GUIDE.md` step by step: delete the root Vite/TypeScript preview files, move `android/*` back to root, revert the 4 lines in `.github/workflows/build-apk.yml`, clean `.gitignore`, and delete `RESTORE_TO_ROOT_GUIDE.md`."*
