<p align="center">
  <img src="docs/assets/logo.svg" alt="Ranobes DL Logo" width="112" height="112" />
</p>

<h1 align="center">Ranobes DL</h1>

<p align="center">
  <strong>Save Ranobes web novels as clean, formatted offline EPUB books on Android.</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-10%2B%20(API%2029)-3DDC84?logo=android&logoColor=white" alt="Android 10+" />
  <img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0.21" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-283593?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
  <img src="https://img.shields.io/badge/EPUB-3.0-B86B14" alt="EPUB 3.0" />
</p>

## Screenshots

| Home | Downloads | Library | Settings |
| :---: | :---: | :---: | :---: |
| ![Home screen](docs/screenshots/home.png) | ![Downloads screen](docs/screenshots/downloads.png) | ![Library screen](docs/screenshots/library.png) | ![Settings screen](docs/screenshots/settings.png) |

*(Add your device screenshots to `docs/screenshots/` as `home.png`, `downloads.png`, `library.png`, and `settings.png`.)*

## Features

- **Novel Preview & Range Selection:** Paste a Ranobes URL or share it directly from your browser to preview cover art, author, and chapter count, then select an exact range with the synced slider or number fields.
- **Background Downloads with Live Progress:** Runs in a foreground service with a persistent notification showing chapter progress, estimated time remaining, and Pause/Cancel actions.
- **Resume & Chapter Cache:** Chapters and inline images are cached atomically by URL hash so paused, cancelled, or interrupted downloads resume without re-fetching completed chapters.
- **Rich EPUB 3.0 Output:** Preserves bold (`<strong>`), italics (`<em>`), horizontal rules, cover art, and inline chapter images with clean book styling.
- **Skipped-Chapter Reporting & Retry:** Tracks unreadable or failed chapters per download and lets you retry only the skipped chapters and rebuild the EPUB.
- **Manual Security Check:** Opens Ranobes' security check in an in-app WebView sharing cookies directly with the downloader—no bypasses, no manual cookie copying.
- **Built-in Library:** Browse downloaded EPUBs in a cover grid, open them in any reader app, share them, delete them, or check Ranobes for newly released chapters.
- **Calm Book-Inspired Design:** Deep indigo and warm amber palette with Off-White Light, True Dark, and optional Material You Dynamic Color (Android 12+), plus adaptive, monochrome, and splash icons.
- **Flexible Storage:** Saves to `Downloads` via MediaStore by default, or to any custom folder via Android's folder picker (SAF).
- **Private & Clean:** No ads, no logins, and no analytics.

## Install

1. Open the repository's **Actions** tab and select the latest **Build APK** run (or open **Releases** for tagged builds).
2. Download the `RanobesDL-apk` artifact and extract `RanobesDL.apk`.
3. Install the APK on your Android 10+ device (allow installs from your browser or file manager when prompted).

## Usage

1. Copy a Ranobes novel link (e.g., `https://ranobes.top/novels/...`) and tap **Paste** on **Home**, or share the page straight from your browser to **Ranobes DL**.
2. Review the novel preview, adjust the **From / To** chapter range, and tap **Download EPUB**.
3. Track progress, ETA, pause/resume, or retry skipped chapters in **Downloads**.
4. Open, share, or check for new chapters anytime in **Library**.

## Build Instructions

### Local Build
- **Requirements:** Android Studio Koala or newer, JDK 17, Android SDK 35 (`minSdk 29`).
- Clone the repo and run:
  ```bash
  ./gradlew testDebugUnitTest assembleDebug
  ```
- Output APK: `app/build/outputs/apk/debug/app-debug.apk`.

### GitHub Actions
- Every push to `main`/`master` and every pull request runs unit tests (`testDebugUnitTest`) and builds `RanobesDL.apk`.
- Pushing a version tag such as `v2.0.0` automatically creates a GitHub Release with `RanobesDL.apk` attached.

## Project Structure

```text
app/src/main/java/app/ranobesdl/
├── RanobesApp.kt               # Application container & crash-resume recovery
├── MainActivity.kt             # Compose host, SplashScreen, Share intent handling
├── CaptchaActivity.kt          # Manual WebView security check (shared CookieManager)
├── core/
│   ├── network/                # RanobesParser (pure JVM), RanobesClient, WebViewCookieJar
│   └── epub/                   # EpubBuilder (EPUB 3.0), ChapterCache, EpubStorage
├── data/
│   ├── db/                     # Room entities, DAOs, AppDatabase
│   ├── preferences/            # DataStore SettingsRepository
│   └── repository/             # DownloadRepository
├── service/                    # Foreground DownloadService, Notifications, Coordinator
└── ui/
    ├── theme/                  # Indigo/Amber M3 theme (Off-White, True Dark, Dynamic)
    ├── components/             # Shimmer, BookCoverImage, Empty/Error states
    ├── navigation/             # 4-tab bottom NavigationBar
    ├── home/                   # HomeScreen + HomeViewModel
    ├── downloads/              # DownloadsScreen + DownloadsViewModel
    ├── library/                # LibraryScreen + LibraryViewModel
    └── settings/               # SettingsScreen + SettingsViewModel
```

## Troubleshooting

- **Repeated security checks or rate limiting:** Open **Settings** and increase **Request Delay** (for example, `2.5 s` – `4.0 s`).
- **Security check window doesn't close automatically:** Wait for the actual novel or chapter page to finish loading, then tap **Done** (or **Reload** if the challenge failed to render).
- **Custom save folder permission lost:** Open **Settings → Save Folder** and either re-select the folder or tap **Reset to Downloads**.
- **Website layout changed:** All Ranobes HTML/JSON selectors live in `core/network/RanobesParser.kt`.

## Personal-Use Note

Ranobes DL is built strictly for personal offline reading. Please respect site rate limits, keep request delays reasonable, and support the authors and translators of the novels you read.
