# Ranobes DL — Project Notes & Architecture Checklist

> **Rule:** Review this file before starting any feature or refactor. Every invariant below is mandatory.

---

## 1. Non-Negotiable Guardrails
- **Session & Network Compatibility:**
  - `WebViewCookieJar` shares cookies directly with `CookieManager` (shared between Browse `WebView`, `CaptchaActivity`, and `RanobesClient`).
  - `UserAgentProvider` strips `; wv` so both WebView and OkHttp use the exact same mobile Chrome User-Agent.
  - `RanobesClient` & `RanobesParser` (`parseNovel`, `parseListPage`, `parseChapter`, `parseChapterPageLinks`, `isChallenge`, `403` -> `ChallengeException`, `429`/`503` -> `RateLimitException`).
  - Manual security check in Browse and `CaptchaActivity` (no bypass).
- **Storage & Data Safety:**
  - Atomic SHA-1 URL-keyed chapter caching (`ChapterCache`, backward-compatible with legacy `.txt` files).
  - Room `AppDatabase` (v2) with explicit `DatabaseMigrations.MIGRATION_1_2` and **no** `fallbackToDestructiveMigration()`.
  - Chapters in `tracked_chapters` are uniquely keyed by canonical URL per novel (`(novelId, chapterUrl)`) so site renumbering never loses downloaded/read/failed flags.
  - MediaStore `Downloads` EPUB output with `IS_PENDING` atomic write plus optional SAF custom folder (`EpubStorage`), with missing/moved EPUB detection.
  - Full JSON Library backup export/import (`LibraryBackupManager`) via SAF.
- **Craft & Hygiene:**
  - `minSdk = 29`, `targetSdk = 35`, JDK 17.
  - All user-facing strings in `res/values/strings.xml`, zero `TODO`s or placeholders, `48dp` minimum touch targets, TalkBack `contentDescription`s.

---

## 2. Visual Direction & Theme
- **Stack:** Jetpack Compose + Material 3.
- **Palette:** Deep Indigo primary (`#283593` light / `#9FA8DA` dark), Warm Amber accent (`#B86B14` light / `#FFB74D` dark), Off-White paper light (`#FAF8F5`) and True-Dark AMOLED (`#0A0B0F`, `#13151C`, `#1C1F2A`), optional Dynamic Color on Android 12+.
- **Typography:** Serif headlines/titles (`RanobesTypography`) paired with clean Sans body and tabular-numeral labels.

---

## 3. Modules & Features (v3.0.0)
1. **Navigation:** Bottom bar tabs in order: `Browse`, `Library`, `Downloads`, `Settings`, plus sub-routes for `NovelDetailScreen`, `ReaderScreen`, and `AdBlockRulesScreen`.
2. **Browse & Ad Blocking:**
   - Full mobile `WebView` with Back, Forward, Refresh, Home, progress bar, pull-to-refresh, system back, last-page persistence, and shared cookies/UA.
   - Floating **Download** (opens Download Preview & Chapter Range bottom sheet, also triggered by Android Share Sheet) and **Read here** (opens chapter directly in built-in Reader) buttons.
   - `AdBlockEngine` backed by editable `adblock_rules.json` (domain/URL blocking, pop-up & ad-redirect blocking, cosmetic CSS hiding) with an unconditional protected allowlist for security checks and core Ranobes scripts.
3. **Reader & Text-to-Speech:**
   - Reads cached chapters, saved EPUBs (`EpubReader`), and online chapters (`RanobesClient`).
   - Font family, size, line spacing, margins, Light/Sepia/Dark themes, Scroll or Page mode, chapter list, next/prev, bookmarks, and automatic position persistence.
   - Foreground `TtsService` (`mediaPlayback`, `MediaSessionCompat`, `MediaStyle`, `AudioFocus`, `WakeLock`) preferring `com.google.android.tts` with install guidance, sentence-boundary text chunking (`TtsTextChunker`), speed (`0.5x`–`4.0x`), pitch, voice/language picker, sleep timer, auto-continue to next chapter, paragraph highlight, and smart auto-scroll.
4. **Novel Tracking, Library & Updates:**
   - Tracks cover, title, author, source link, downloaded ranges with gaps (`ChapterRangeFormatter`), site total & new count, failed/skipped chapters, last read & TTS position, EPUB files (range, size, date, location, missing detection), and status (`Reading`, `Plan to read`, `Completed`, `Dropped`).
   - Library cards (`Downloaded X / Y · Read Z`, progress bar, `+N New` badge), search, sort, status filter, and manual **Check all**.
   - Novel Detail screen with status selector, range summary, EPUB list, one-tap **Continue reading / Download new / Download missing / Retry failed**, and status-marked chapter list.
   - Optional daily `WorkManager` background check (`UpdateCheckWorker`) respecting request delay & rate limits, posting a prompt to open the app if a security check appears.
