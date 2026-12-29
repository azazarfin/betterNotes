# BetterNotes

A calm, Warm Editorial Paper native Android notes app designed for non-technical users.

## Highlights

- **Smart AI Paste (ChatGPT, Claude, Gemini, Perplexity):** Copy or Share any chatbot response and BetterNotes automatically formats headings, bold/italic/strikethrough/highlights, scrollable aligned tables, copyable code cards, and readable offline LaTeX math — with zero raw syntax clutter and 1-tap Undo.
- **Effortless Keyboard Annotation Cues:** Type natural cues (`Note: `, `Important: `, `! `, `? `, `Tip: `, `Todo: `, `[] `, `- `, `1. `, `> `) and lines transform smoothly into styled editorial cards, checklists, or lists without opening menus.
- **Read & Annotate Markdown, Word (`.docx`), and PDF:**
  - `.md` and `.docx` import cleanly as editable rich notes (including headings, lists, tables, and embedded images).
  - `.pdf` opens in a visual page reader with smooth zoom where tapping any page drops a keyboard-cued annotation pin, plus 1-tap "Extract text to editable note".
- **Zero-Knowledge End-to-End Encrypted Accounts + Skip Mode:**
  - Create an encrypted account (PBKDF2-HMAC-SHA256 310,000 iterations + AES-256-GCM + one-time Recovery Key + Fingerprint quick-unlock), OR tap **Skip — save on this device** (and upgrade later with automatic encrypted migration).
  - Supports both the included zero-knowledge Node 22 sync server ([`server/`](server/README.md)) and Supabase ([`supabase/`](supabase/README.md)).
- **Warm Editorial Paper UI:** Warm Light Paper and Dark Folio themes crafted with bundled **Newsreader**, **Plus Jakarta Sans**, and **JetBrains Mono** fonts, plus note-reading controls (`Aa`) for warmth, text size, and cotton-paper texture.

## Quick Start

### 1. Configure Local Environment (Optional)
Create/update gitignored `local.properties`:
```properties
sdk.dir=/path/to/Android/Sdk
# Optional: bake a default self-hosted sync URL into local builds
betternotes.syncUrl=https://notes.yourdomain.com
```

### 2. Run the Zero-Knowledge Sync Server (Optional)
```bash
cd server
npm start
```

### 3. Build & Test the Android App
```bash
# Unit tests
./gradlew testDebugUnitTest

# Debug build (installs side-by-side as "BetterNotes (Dev)")
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Releases & Continuous Signing

BetterNotes ships with automated GitHub Actions CI ([`ci.yml`](.github/workflows/ci.yml)) and tag-driven continuously signed releases ([`release.yml`](.github/workflows/release.yml)) so every new APK updates cleanly over the previous version without uninstalling or losing notes.

See **[`RELEASING.md`](RELEASING.md)** for the 5-minute keystore & GitHub Secrets setup guide.
