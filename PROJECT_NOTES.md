# Ranobes DL — Project Notes & Requirements Checklist

> **Rule:** Review this file before starting every implementation phase. Every requirement below is mandatory.

---

## 1. Non-Negotiable Guardrails
- **Nothing that works now may break:**
  - `WebViewCookieJar` sharing cookies directly with `CookieManager`
  - `RanobesClient` parsing (`parseNovel`, `parseListPage`, `parseChapter`, `isChallenge`, `403` -> `ChallengeException`, `429`/`503` -> `RateLimitException`)
  - `CaptchaActivity` manual WebView security check (no bypass, matching User-Agent, third-party cookies, 2-poll clear detection + manual Done)
  - Atomic SHA-1 URL-keyed chapter caching and resume (backward-compatible with existing `.txt` cache files)
  - Rate-limit backoff and request delay
  - MediaStore `Downloads` EPUB output with `IS_PENDING` atomic write (plus optional SAF custom folder)
  - Valid EPUB 3.0 structure (`mimetype` stored uncompressed first, `container.xml`, `content.opf`, `nav.xhtml`, cover image)
  - `minSdk = 29` (Android 10+)
  - GitHub Actions CI build producing `RanobesDL.apk` artifact and tagged releases
- **Resilience & Edge Cases:**
  - Handle screen rotation cleanly (ViewModel + state restoration + background service/worker)
  - Handle no internet / network drop gracefully
  - Handle bad or non-Ranobes URLs with clear inline validation
  - Handle full storage (`ENOSPC` / `IOException`) cleanly without leaving corrupt EPUBs
  - Handle app killed mid-download (Room-persisted queue state + chapter cache -> automatic/one-tap resume)
- **Accessibility & Craft:**
  - Large font scaling support (no clipped text, `sp` typography, flexible layouts)
  - TalkBack support (`contentDescription`, semantic roles, live regions for status)
  - Minimum `48dp` touch targets for all interactive controls
  - WCAG AA+ contrast in both light and true-dark themes
- **Code Hygiene:**
  - Zero hardcoded user-facing strings (all in `res/values/strings.xml`)
  - Zero placeholders, stubs, or `TODO`s
  - Zero ads, logins, or analytics

---

## 2. Visual Direction & Theme
- **Stack:** Jetpack Compose + Material 3 (feels like a premium reading app, not a utility form)
- **Palette:**
  - Deep Indigo primary (`#283593` light / `#9FA8DA` dark)
  - Warm Amber accent (`#C87A19` light / `#FFB74D` dark)
  - Off-White paper light theme (`#FAF8F5` background, `#F2EFE9` surface variant, `#FFFFFF` elevated cards)
  - True-Dark AMOLED-friendly theme (`#0A0B0F` background, `#13151C` surface, `#1C1F2A` elevated cards)
  - Optional Material You Dynamic Color toggle (Android 12+)
- **Layout & Motion:**
  - Large cover art (2:3 book aspect ratio), rounded cards (`16dp`–`20dp`), clear serif/sans type hierarchy, consistent `8dp` spacing grid
  - Smooth navigation & content transitions, animated progress bars, skeleton shimmer loading, subtle haptic feedback
  - Thoughtfully designed empty and error screens with actionable recovery buttons

---

## 3. Logo & Brand Assets
- Original vector logo: **open book merged with a downward download arrow**, crisp and readable at small sizes (`24dp` notification icon to `108dp` adaptive launcher)
- Assets to ship:
  - Adaptive launcher icon (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml`)
  - Android 13+ themed monochrome icon (`ic_launcher_monochrome.xml`)
  - Android 12+ Splash Screen (`androidx.core:core-splashscreen`)
  - Status bar notification icon (`ic_stat_download.xml`, single-color vector)
  - Standalone SVG copy for README (`docs/assets/logo.svg`)

---

## 4. Screens & Features
1. **Home:**
   - Paste from clipboard button + Android Share Sheet (`ACTION_SEND` `text/plain`) intent handling
   - Novel preview card (large cover art, title, author, total chapter count, skeleton shimmer while fetching)
   - Chapter range selector: dual-thumb `RangeSlider` synchronized with `From` and `To` numeric fields + quick "All" chip
   - Primary "Download EPUB" action
2. **Downloads:**
   - Active & queued jobs list backed by Room
   - Per-job progress bar, chapter counter (`42 / 120`), estimated time remaining (ETA), current status (Fetching list, Downloading, Waiting for security check, Rate limited, Building EPUB, Paused, Failed, Completed)
   - Controls: Pause, Resume, Cancel, Retry, and "Solve Security Check" prompt when paused on challenge
   - Skipped chapters report badge/expandable list + "Retry Skipped" action
3. **Library:**
   - 2-column (adaptive on wide screens) cover art grid of downloaded EPUBs
   - Tap/menu actions: Open in reader app (`ACTION_VIEW` with `application/epub+zip`), Share (`ACTION_SEND`), Delete (file + library entry), Check for new chapters (compares remote total vs downloaded range, offers 1-tap download of new chapters)
   - Designed empty state
4. **Settings:**
   - Theme mode (System / Light / Dark) + Dynamic Color toggle (Android 12+)
   - Request delay slider (e.g., `500ms` – `5000ms`, default `1500ms`)
   - Save folder picker (default `Downloads` via MediaStore, or custom folder via SAF `ACTION_OPEN_DOCUMENT_TREE`)
   - Clear chapter cache (shows current cache size in MB, confirmation dialog)
   - About section (version, app description, personal-use note, open-source licenses/stack)

---

## 5. Engineering Architecture
- **Pattern:** MVVM + Repository + Room (`DownloadJobEntity`, `LibraryBookEntity`, `SkippedChapterEntity`) + Preferences DataStore (`SettingsRepository`)
- **Background Execution:** Foreground `DownloadService` (with `FOREGROUND_SERVICE_DATA_SYNC`, persistent progress notification with Pause/Cancel actions, and tap-to-solve notification when security check triggers) + WorkManager/boot-safe state reconciliation on app restart
- **Rich EPUB Output:**
  - Preserve `<strong>`/`<b>`, `<em>`/`<i>`, `<br/>`, `<hr/>`, and inline `<img>` elements from `#arrticle`
  - Download & embed chapter images in `OEBPS/images/` with proper MIME types and manifest entries
  - Clean book stylesheet (`OEBPS/style.css`)
  - Report skipped chapters and allow targeted retry + EPUB rebuild
- **Testing & CI:**
  - JUnit unit tests for `RanobesParser` (`parseNovel`, `parseListPage`, `parseChapter` with bold/italics/images/ads) and `EpubBuilder` (ZIP structure, uncompressed `mimetype`, OPF manifest/spine, XHTML validity, embedded images)
  - GitHub Actions workflow running `./gradlew testDebugUnitTest assembleDebug` and uploading `RanobesDL.apk`

---

## 6. README
- Logo (`docs/assets/logo.svg`), one-line pitch, badges, real screenshot placeholders (`docs/screenshots/...`), features (only actually working features), install steps, usage, build instructions, project structure, troubleshooting, personal-use note

---

## 7. Build Phases
- **Phase 0 (Current):** Plan, color palette, logo concept, screen layouts, and `PROJECT_NOTES.md` -> wait for user OK.
- **Phase 1 — Foundation, Theme, Branding & Build System:** Gradle setup (Compose, M3, Room, DataStore, Coil, Navigation, Splash Screen, JUnit), full vector logo suite (adaptive, monochrome, splash, notification, SVG), Material 3 theme (Deep Indigo + Warm Amber, Off-White & True-Dark, Dynamic Color), `strings.xml`, app shell with bottom navigation.
- **Phase 2 — Core Engine, Rich Parsing, EPUB Builder & Unit Tests:** Refactored `RanobesClient` & `RanobesParser` (bold/italics/images), rich `EpubBuilder` (XHTML + inline images + CSS), `ChapterCache` (backward-compatible), Room DB + DataStore repositories, comprehensive unit tests for parsing and EPUB output.
- **Phase 3 — Background Download Service, Security Check & Queue:** Foreground `DownloadService` with rich notification (progress, ETA, pause/resume/cancel, security-check alert), upgraded `CaptchaActivity` (Compose/M3 top bar, Reload + Done, image loading enabled), skipped-chapter tracking & retry, full edge-case handling (rotation, offline, storage full, process death recovery).
- **Phase 4 — UI Screens & Polish:** Home (paste/share, shimmer preview, range slider + inputs), Downloads (queue cards, ETA, pause/resume/cancel/retry, skipped chapters sheet), Library (cover grid, open/share/delete, check for new chapters), Settings (theme, dynamic color, delay, SAF folder picker, cache size & clear, about), empty/error screens, animations & haptics, TalkBack & font-scale pass.
- **Phase 5 — README, CI Verification & Final Audit:** Updated GitHub Actions (`testDebugUnitTest` + `assembleDebug`), complete README with `docs/assets/logo.svg`, full audit against `PROJECT_NOTES.md`.
