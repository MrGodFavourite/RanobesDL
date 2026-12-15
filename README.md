<p align="center">
  <img src="docs/assets/logo.svg" alt="Ranobes DL Logo" width="96" height="96" />
</p>

<h1 align="center">Ranobes DL</h1>

<p align="center">
  An Android Material 3 app for browsing Ranobes, reading and listening with Text-to-Speech, tracking novels, and archiving clean offline EPUB 3.0 books.
</p>

# RanobesDL (Ranobes DL)

An Android app to browse Ranobes, download light novels as EPUB, and read offline with built-in text-to-speech (TTS).

- **GitHub Repository:** https://github.com/MrGodFavourite/RanobesDL
- **Download Latest APK:** https://github.com/MrGodFavourite/RanobesDL/releases

## Features

- **Built-in Browser (`Browse`)** — Mobile WebView sharing cookies and User-Agent directly with the downloader, with Back/Forward/Refresh/Home, pull-to-refresh, last-page persistence, manual in-page security checks, and contextual **Download** and **Read here** floating buttons.
- **Editable Ad Blocking** — Blocks ad/tracker requests, pop-ups, ad redirects, and ad containers via an editable `adblock_rules.json` file with an on/off toggle, while keeping security checks and core Ranobes scripts unconditionally protected.
- **Built-in Reader** — Reads cached chapters, saved EPUBs, and online chapters with Light/Sepia/Dark themes, Serif/Sans/Mono fonts, adjustable size/line spacing/margins, Scroll or Page mode, chapter list, bookmarks, and saved reading position.
- **Background Text-to-Speech** — Prefers Google Speech Services (`com.google.android.tts`), chunks long paragraphs safely under engine limits, highlights and auto-scrolls to the spoken paragraph, and keeps playing with the screen off via notification, lock-screen, and headset controls, audio focus (pauses on calls), sleep timer, and auto-continue to the next chapter.
- **Novel Tracking & Library** — Tracks downloaded chapter ranges (including gaps like `1–200, 251–300`), total/new/failed chapters, reading & TTS position, EPUB files with moved/deleted detection, and reading status (`Reading`, `Plan to read`, `Completed`, `Dropped`), with one-tap **Continue reading**, **Download new**, **Download missing**, and **Retry failed**.
- **Updates & Data Safety** — Manual **Check all** and optional daily background check (`WorkManager`) with rate-limit/delay compliance, explicit Room `v1 → v2` migrations, URL-keyed chapter matching, local cache import, and JSON Library backup/restore.

## Build Instructions

- **Requirements:** Android Studio Koala+, JDK 17, Android SDK 35 (`minSdk = 29`).
- **Run unit tests and build debug APK:**
  ```bash
  ./gradlew testDebugUnitTest assembleDebug
  ```
- **Output APK:** `app/build/outputs/apk/debug/app-debug.apk`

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
│   └── tts/                        # TtsTextChunker & Google TTS helper
├── data/
│   ├── db/                         # Room v2 AppDatabase, Migrations, Entities, Daos
│   ├── preferences/                # DataStore SettingsRepository
│   └── repository/                 # DownloadRepository, TrackerRepository, ReaderRepository
├── service/
│   ├── DownloadService.kt          # Foreground dataSync downloader + tracker sync
│   ├── TtsService.kt               # Foreground mediaPlayback TTS + MediaSession
│   └── UpdateCheckWorker.kt        # Daily WorkManager background update checker
└── ui/
    ├── browse/                     # BrowseScreen, BrowseViewModel, AdBlockRulesScreen
    ├── components/                 # Reusable Material 3 cards, covers, shimmer, pills
    ├── downloads/                  # DownloadsScreen & DownloadsViewModel
    ├── library/                    # LibraryScreen, NovelDetailScreen & ViewModels
    ├── navigation/                 # NavGraph (Browse, Library, Downloads, Settings)
    ├── reader/                     # ReaderScreen & ReaderViewModel (Scroll/Page + TTS)
    ├── settings/                   # SettingsScreen & SettingsViewModel
    └── theme/                      # Material 3 Deep Indigo + Warm Amber theme
```

## Personal-Use Note

This is an open-source personal utility for offline reading and archiving. It contains no ads, no telemetry, and no security-check bypasses.
