<p align="center">
  <img src="docs/assets/logo.svg" alt="Ranobes DL Logo" width="96" height="96" />
</p>

<h1 align="center">Ranobes DL</h1>

<p align="center">
  An Android Material 3 app for browsing Ranobes, reading and listening with Text-to-Speech, tracking novels, and archiving clean offline EPUB 3.0 books.
</p>

# RanobesDL (Ranobes DL) — v3.2.0

An Android app to browse Ranobes, download light novels as EPUB, and read offline with a QuickNovel-inspired OLED reader, background TTS, and built-in GitHub Releases auto-updater.

- **GitHub Repository:** https://github.com/MrGodFavourite/RanobesDL
- **Download Latest APK:** https://github.com/MrGodFavourite/RanobesDL/releases

## Features

- **Native Browse & Novel Pages (`Browse`)** — Native Material 3 catalog with 2-column cover grid / list toggle, infinite scroll, title search, genre filters, lazy chapter list, and manual in-app security check (`CaptchaActivity`) sharing session cookies with the downloader.
- **QuickNovel-Style Built-in Reader** — Pure black `#000000` OLED default surface with Serif typography, continuous multi-chapter vertical scroll (plus Page mode), selectable text (`SelectionContainer`), minimal 2-line dark top bar, thin bottom footer overlay (clock, optional chapter name, reading progress %, optional battery %), 4-icon bottom action bar (rotation lock, start TTS, chapters/bookmarks, settings), and a 3-tab Reader Settings sheet (`Text | General | Voice`).
- **Background Text-to-Speech (`TtsService`)** — QuickNovel-style 4-button media bar (`Rewind | Stop | Pause/Play | Fast-Forward`; tap = prev/next sentence, long-press = prev/next chapter), rounded in-text spoken-line highlight that wraps cleanly across lines, tap-any-line to start TTS, smart auto-scroll that yields to manual scrolling, background next-chapter pre-fetching, sleep timer, and MediaStyle lock-screen/headset controls.
- **OLED Themes & Material 3 Polish** — System, Light, Dark, **Red OLED** (`#000000` + `#E53935`/`#FF5252`), and **Purple OLED** (`#000000` + `#B388FF`/`#7C4DFF`) themes with flat OLED surfaces, crisp hairline borders, and a live palette preview in Settings.
- **In-App Updater (GitHub Releases)** — Checks `MrGodFavourite/RanobesDL` releases on launch (throttled to 12 hours), once daily via `AppUpdateWorker`, or on demand in **Settings → About & Updates**. Renders Markdown release notes, selects the best ABI APK (`arm64-v8a`, `armeabi-v7a`, or `universal`), verifies file size and SHA-256 checksum, and installs via `FileProvider`.
- **Novel Tracking, Library & Data Safety** — Tracks downloaded chapter ranges with gaps, reading & TTS position, EPUB files with moved/deleted detection, reading statuses, daily chapter update checks (`UpdateCheckWorker`), explicit Room `v1 → v2` migrations, local cache import, and JSON Library backup/restore.

## In-Place Update Signing Note

Android requires an updated APK to be signed with the **same signing key** as the currently installed app. Configure these GitHub Actions repository secrets before tagging a release so all releases share one consistent signing key:

- `KEYSTORE_BASE64` — base64-encoded `.jks` / `.keystore` file
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

If those secrets are not set, GitHub Actions falls back to the debug keystore and emits a workflow warning.

## Build Instructions

- **Requirements:** Android Studio Koala+, JDK 17, Android SDK 35 (`minSdk = 29`).
- **Run unit tests and build debug APK:**
  ```bash
  ./gradlew testDebugUnitTest assembleDebug
  ```
- **Output APKs:** `app/build/outputs/apk/debug/` (`arm64-v8a`, `armeabi-v7a`, and `universal`).

## Project Structure

```text
app/src/main/java/app/ranobesdl/
├── RanobesApp.kt                   # Application DI container & startup sync
├── MainActivity.kt                 # Edge-to-edge Compose host & Share Sheet intent
├── CaptchaActivity.kt              # Manual WebView security check for background jobs
├── core/
│   ├── adblock/                    # AdBlockEngine & editable JSON rules model
│   ├── backup/                     # LibraryBackupManager JSON export/import
│   ├── epub/                       # ChapterCache, EpubBuilder, EpubReader, EpubStorage
│   ├── network/                    # RanobesClient, RanobesParser, RanobesUrlClassifier
│   ├── reader/                     # ChapterParagraphParser (XHTML -> ReaderBlock)
│   ├── tracking/                   # ChapterRangeFormatter (ranges & gap calculation)
│   ├── tts/                        # TtsTextChunker & Google TTS helper
│   └── update/                     # SemanticVersion, GithubReleaseClient, ApkDownloader, AppUpdateManager
├── data/
│   ├── db/                         # Room v2 AppDatabase, Migrations, Entities, Daos
│   ├── preferences/                # DataStore SettingsRepository
│   └── repository/                 # DownloadRepository, TrackerRepository, ReaderRepository
├── service/
│   ├── DownloadService.kt          # Foreground dataSync downloader + tracker sync
│   ├── TtsService.kt               # Foreground mediaPlayback TTS + MediaSession + chapter pre-fetch
│   ├── UpdateCheckWorker.kt        # Daily WorkManager background novel update checker
│   └── AppUpdateWorker.kt          # Daily WorkManager background GitHub Releases checker
└── ui/
    ├── browse/                     # BrowseScreen, BrowseNovelScreen & ViewModels
    ├── components/                 # Reusable Material 3 cards, covers, shimmer, pills
    ├── downloads/                  # DownloadsScreen & DownloadsViewModel
    ├── library/                    # LibraryScreen, NovelDetailScreen & ViewModels
    ├── navigation/                 # NavGraph (Browse, Library, Downloads, Settings) + global update dialog
    ├── reader/                     # Modular QuickNovel-style Reader (TopBar, Footer, ActionBar, TTS Bar, Highlight, Sheets)
    ├── settings/                   # SettingsScreen & SettingsViewModel (Themes, Storage, About & Updates)
    ├── theme/                      # Material 3 + Red OLED / Purple OLED themes
    └── update/                     # MarkdownRenderer & AppUpdateDialogHost
```

## Personal-Use Note

This is an open-source personal utility for offline reading and archiving. It contains no ads, no telemetry, and no security-check bypasses.
