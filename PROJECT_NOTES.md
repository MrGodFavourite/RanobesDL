# Ranobes DL — Project Notes & Architecture Checklist

> **Rule:** Review this file before starting any feature or refactor. Every invariant below is mandatory.

---

## 1. Non-Negotiable Guardrails
- **Session & Network Compatibility:**
  - `WebViewCookieJar` shares cookies directly with `CookieManager` (shared between `CaptchaActivity`, `RanobesClient`, and Coil cover loading).
  - `UserAgentProvider` strips `; wv` so both `CaptchaActivity` WebView and OkHttp use the exact same mobile Chrome User-Agent.
  - `RanobesClient`, `RanobesParser` (`parseCatalogPage`, `parseNovel`, `parseListPage`, `parseChapter`, `parseChapterPageLinks`, `isChallenge`, `403` -> `ChallengeException`, `429`/`503` -> `RateLimitException`), and `ChapterListLayout` / `LazyChapterListResolver`.
  - Manual security check in `CaptchaActivity` only (no bypass); normal browsing never displays a WebView.
  - **Updater Network Isolation:** `GithubReleaseClient` and `ApkDownloader` use a dedicated `OkHttpClient` with zero Ranobes cookies.
- **Lazy Chapter List & Incremental Persistence:**
  - Never iterate all chapter list pages up front. Measure the real page layout from page 1, the last page (oldest), and page 2 (when `pagesCount >= 3`) using `ChapterListLayout` / `LazyChapterListResolver`, fetching only the list pages needed for the selected chapter range.
  - Persist every parsed list page immediately to Room via `TrackerRepository.reconcileChapterRange(...)` (URL-keyed, preserving downloaded/read/failed flags) so cancel/resume/re-download skips already-saved pages and cached chapters.
- **Storage & Data Safety:**
  - Atomic SHA-1 URL-keyed chapter caching (`ChapterCache`, backward-compatible with legacy `.txt` files).
  - Room `AppDatabase` (v2) with explicit `DatabaseMigrations.MIGRATION_1_2` and **no** `fallbackToDestructiveMigration()`. New reader/updater preferences belong in DataStore (`SettingsRepository`), never by bumping Room unless a real table change is required.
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
- **Themes:** System, Light (`#FAF8F5`), Dark (`#0A0B0F`), **Red OLED** (`#000000` bg, `#E53935`/`#FF5252` accent), and **Purple OLED** (`#000000` bg, `#B388FF`/`#7C4DFF` accent). Dynamic color is intentionally disabled on OLED themes so custom accents are preserved.
- **Surface Hierarchy:** Flat OLED surfaces (`#000000`, `#0D0D10`, `#141418`) with subtle `1dp` hairline borders instead of muddy elevation tints.
- **Typography:** Serif headlines/titles (`RanobesTypography`) paired with clean Sans body and tabular-numeral labels.

---

## 3. Modules & Features (v3.2.0)
1. **Navigation:** Bottom bar tabs in order: `Browse`, `Library`, `Downloads`, `Settings`, plus sub-routes for `BrowseNovelScreen`, `NovelDetailScreen`, and `ReaderScreen`, and root-level `AppUpdateDialogHost`.
2. **Native Compose Browse & Novel Page:**
   - Fully native Material 3 catalog (`BrowseScreen`) with 2-column cover grid / list toggle, infinite scroll, title search, genre filters, shimmer skeletons, Coil disk-cached covers, and preserved scroll position.
   - Native novel detail screen (`BrowseNovelScreen`) with lazy paginated chapter list, **Read**, **Download**, and **Add to Library**.
3. **Fast Lazy Downloads (`DownloadService`):**
   - Resolves chapter URLs page-by-page via `LazyChapterListResolver`, persisting each list page to Room immediately and reusing cached chapters across pause/resume/cancel/re-download.
4. **QuickNovel-Style Reader & Text-to-Speech (`ui/reader/*` + `TtsService`):**
   - Modular Compose reader (`ReaderScreen`, `ReaderTopBar`, `ReaderBottomActionBar`, `ReaderTtsControlBar`, `ReaderFooterOverlay`, `ReaderContent`, `SpokenHighlight`, `ReaderSettingsSheet`, `TtsSettingsSheet`, `ReaderPalette`).
   - Pure `#000000` OLED default surface, 2-line dark top bar (zero right icons), continuous multi-chapter vertical scroll (plus Page mode), selectable text (`SelectionContainer`), thin bottom footer (clock, optional chapter name, progress %, optional battery %), 4-icon bottom bar (rotate lock, volume/TTS, chapters/bookmarks, settings), and 3-tab settings sheet (`Text | General | Voice`).
   - Spoken-line rounded highlight drawn behind text via `TextLayoutResult` (`Modifier.drawSpokenHighlight`), tap-line-to-start-TTS, smart auto-scroll pausing after manual scroll, 4-button TTS media bar (`Rewind | Stop | Pause/Play | Fast-Forward` with long-press prev/next chapter), and QuickNovel-aligned `MediaStyle` notification + background next-chapter pre-fetch in `TtsService`.
5. **In-App Updater (`core/update/*`, `ui/update/*`, `AppUpdateWorker`):**
   - Queries GitHub Releases (`MrGodFavourite/RanobesDL`) with SemVer 2.0.0 comparison (+ `versionCode` fallback), 12h launch throttle, daily `AppUpdateWorker`, ABI-aware APK selection, size + SHA-256 verification, `FileProvider` install intent, `ACTION_MANAGE_UNKNOWN_APP_SOURCES` flow, and Markdown release notes dialog.
6. **Novel Tracking, Library & Updates:**
   - Tracks downloaded chapter ranges with gaps, site total & new count, failed chapters, reading & TTS position, EPUB files, and reading status, plus optional daily `UpdateCheckWorker`.
