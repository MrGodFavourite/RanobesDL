<div align="center">

<img src="docs/assets/logo.svg" alt="Ranobes DL logo" width="96" height="96" />

# Ranobes DL

**Browse, read, listen and archive Ranobes web novels on Android.**

[![Release](https://img.shields.io/github/v/release/MrGodFavourite/RanobesDL?style=for-the-badge&color=e53935)](https://github.com/MrGodFavourite/RanobesDL/releases/latest)
![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)

[**Download**](https://github.com/MrGodFavourite/RanobesDL/releases/latest) · [Features](#-features) · [Build](#-build) · [Report a bug](https://github.com/MrGodFavourite/RanobesDL/issues)

</div>

---

## ✨ Features

| | |
|---|---|
| 🌐 **Browse** | Native catalog with grid or list view, search and genre filters |
| 📥 **Download** | Chapter ranges saved as clean, offline EPUB 3.0 books |
| 📖 **Read** | OLED-black reader with scroll and page modes, and bookmarks |
| 🎧 **Listen** | Background text-to-speech with line highlighting and sleep timer |
| 📚 **Library** | Reading progress, new-chapter checks, JSON backup and restore |
| 🎨 **Themes** | System, Light, Dark, Red OLED and Purple OLED |
| 🔄 **Updates** | In-app updates from GitHub Releases with SHA-256 verification |

## 📸 Screenshots

| Browse | Library | Downloads | Settings |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/browse.jpg" alt="Browse screen" width="200" /> | <img src="docs/screenshots/library.jpg" alt="Library screen" width="200" /> | <img src="docs/screenshots/downloads.jpg" alt="Downloads screen" width="200" /> | <img src="docs/screenshots/settings.jpg" alt="Settings screen" width="200" /> |

## 📲 Install

1. Open the [latest release](https://github.com/MrGodFavourite/RanobesDL/releases/latest).
2. Download the APK for your device:

| APK | For |
|---|---|
| `arm64-v8a` | Most modern phones |
| `armeabi-v7a` | Older 32-bit devices |
| `universal` | If you are not sure |

3. Open it and allow **Install unknown apps** if Android asks.

## 🛠 Build

Requires **JDK 17**, **Android SDK 35** and **Gradle 8.9**.

```bash
gradle testDebugUnitTest assembleDebug
```

APKs are written to `app/build/outputs/apk/debug/`.

## 🚀 Release

Go to **Actions → Build Ranobes DL APK → Run workflow**, then:

1. Enter a new **Version**, such as `4.0.0`.
2. Set **Build type** to `release`.
3. Turn on **Publish a GitHub Release**.

<details>
<summary><b>Signing secrets</b></summary>

<br>

Updates install over the old app only if both are signed with the same key. Add these under **Settings → Secrets and variables → Actions**:

- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

Without them, the workflow signs with a temporary debug key.

</details>

## 🧱 Tech stack

Kotlin · Jetpack Compose · Material 3 · Room · DataStore · WorkManager · OkHttp · jsoup · Coil

<details>
<summary><b>Project structure</b></summary>

```text
app/src/main/java/app/ranobesdl/
├── core/      network, EPUB, reader, TTS, updater, backup
├── data/      database, preferences, repositories
├── service/   downloads, TTS, background checks
└── ui/        Compose screens and themes
```

</details>

## 📝 Note

A personal, open-source tool for offline reading. No ads, no telemetry and no security-check bypasses. It is not affiliated with Ranobes; please respect the site's limits and the authors' work.
