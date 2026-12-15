# Ranobes DL — Project Notes & Architecture Checklist

> **Rule:** Review this file before starting any feature or refactor. Every invariant below is mandatory.

---

## 1. Non-Negotiable Guardrails
- **Session & Network Compatibility:**
  - `WebViewCookieJar` shares cookies directly with `CookieManager` (shared between `CaptchaActivity`, `RanobesClient`, and Coil cover loading).
  - `UserAgentProvider` strips `; wv` so both `CaptchaActivity` WebView and OkHttp use the exact same mobile Chrome User-Agent.
  - `RanobesClient`, `RanobesParser` (`parseCatalogPage`, `parseNovel`, `parseListPage`, `parseChapter`, `parseChapterPageLinks`, `isChallenge`, `403` -> `ChallengeException`, `429`/`503` -> `RateLimitException`), and `ChapterListLayout` / `LazyChapterListResolver`.
  - Manual security check in `CaptchaActivity` only (no bypass); normal browsing never displays a WebView.
- **Lazy Chapter List & Incremental Persistence:**
  - Never iterate all chapter list pages up front. Measure the real page layout from page 1, the last page (oldest), and page 2 (when `pagesCount >= 3`) using `ChapterListLayout` / `LazyChapterListResolver`, fetching only the list pages needed for the selected chapter range.
  - Persist every parsed list page immediately to Room via `TrackerRepository.reconcileChapterRange(...)` (URL-keyed, preserving downloaded/read/failed flags) so cancel/resume/re-download skips already-saved pages and cached chapters.
- **Storage & Data Safety:**
  - Atomic SHA-1 URL-keyed chapter caching (`ChapterCache`, backward-compatible with legacy `.txt` files).
  - Room `AppDatabase` (v2) with explicit `DatabaseMigrations.MIGRATION_1_2` and **no** `fallbackToDestructiveMigration()`.
  - Chapters in `tracked_chapters` are uniquely keyed by canonical URL per novel (`(novelId, chapterUrl)`) so site renumbering or new chapter releases never lose downloaded/read/failed flags.
  - MediaStore `Downloads` EPUB output with `IS_PENDING` atomic write plus optional SAF custom folder (`EpubStorage`), with missing/moved EPUB detection.
  - Full JSON Library backup export/import (`LibraryBackupManager`) via SAF.
- **Craft & Hygiene:**
  - `minSdk = 29`, `targetSdk = 35`, JDK 17.
  - All user-facing strings in `res/values/strings.xml`, zero `TODO`s or placeholders, `48dp` minimum touch targets, TalkBack `contentDescription`s.
  - Outer `Scaffold` in `NavGraph.kt` sets `contentWindowInsets = WindowInsets(0, 0, 0, 0)` so each screen's `TopAppBar` applies status-bar insets exactly once.

---

## 2. Visual Direction & Theme
- **Stack:** Jetpack Compose + Material 3.
- **Palette:** Deep Indigo primary (`#283593` light / `#9FA8DA` dark), Warm Amber accent (`#B86B14` light / `#FFB74D` dark), Off-White paper light (`#FAF8F5`) and True-Dark AMOLED (`#0A0B0F`, `#13151C`, `#1C1F2A`), optional Dynamic Color on Android 12+.
- **Typography:** Serif headlines/titles (`RanobesTypography`) paired with clean Sans body and tabular-numeral labels.

---

## 3. Modules & Features (v3.1.0)
1. **Navigation:** Bottom bar tabs in order: `Browse`, `Library`, `Downloads`, `Settings`, plus sub-routes for `BrowseNovelScreen`, `NovelDetailScreen`, and `ReaderScreen`.
2. **Native Compose Browse & Novel Page:**
   - Fully native Material 3 catalog (`BrowseScreen`) with 2-column cover grid / list toggle, infinite scroll (`/novels/`), title search (`/f/l.title=<query>/sort=news_read/order=desc/`), genre filter chips (`/tags/genre/<tag>/`), shimmer skeletons, empty/error/retry states, Coil disk-cached covers, and preserved scroll position on back.
   - Native novel detail screen (`BrowseNovelScreen`) opened from Browse cards or Android Share Sheet links: cover, title, author, rating & votes, status, genres, expandable synopsis, chapter count, lazy paginated chapter list (newest/oldest), **Read**, **Download** (range picker bottom sheet), and **Add to Library**.
   - Security checks open `CaptchaActivity` automatically and resume the exact same request once solved.
3. **Fast Lazy Downloads (`DownloadService`):**
   - Resolves chapter URLs page-by-page via `LazyChapterListResolver`, persisting each list page to Room immediately and reusing saved chapter URLs and cached chapter text across pause/resume/cancel/re-download.
   - Unified stage, count, and progress bar between `DownloadsScreen` cards and foreground notifications, honoring configured request delay and rate-limit backoff.
4. **Reader & Text-to-Speech:**
   - Reads cached chapters, saved EPUBs (`EpubReader`), and online chapters (`RanobesClient`).
   - Font family, size, line spacing, margins, Light/Sepia/Dark themes, Scroll or Page mode, chapter list, next/prev, bookmarks, and automatic position persistence.
   - Foreground `TtsService` (`mediaPlayback`, `MediaSessionCompat`, `MediaStyle`, `AudioFocus`, `WakeLock`) preferring `com.google.android.tts` with install guidance, sentence-boundary text chunking (`TtsTextChunker`), speed (`0.5x`–`4.0x`), pitch, voice/language picker, sleep timer, auto-continue to next chapter, paragraph highlight, and smart auto-scroll.
5. **Novel Tracking, Library & Updates:**
   - Tracks cover, title, author, source link, downloaded ranges with gaps (`ChapterRangeFormatter`), site total & new count, failed/skipped chapters, last read & TTS position, EPUB files (range, size, date, location, missing detection), and status (`Reading`, `Plan to read`, `Completed`, `Dropped`).
   - Library cards (`Downloaded X / Y · Read Z`, progress bar, `+N New` badge), search, sort, status filter, and manual **Check all**.
   - Novel Detail screen with status selector, range summary, EPUB list, one-tap **Continue reading / Download new / Download missing / Retry failed**, and status-marked chapter list.
   - Optional daily `WorkManager` background check (`UpdateCheckWorker`) respecting request delay & rate limits, posting a prompt to open the app if a security check appears.
