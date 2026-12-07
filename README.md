# Ranobes DL (Android app)

Paste a ranobes novel URL, pick a chapter range, and get an EPUB in your Downloads folder.

## Get the APK (GitHub)
1. Push this project to your repo (main branch).
2. Open the repo's **Actions** tab, then the "Build APK" run, and download the `RanobesDL-apk` artifact (a zip with `RanobesDL.apk`).
3. Install the APK on your phone (allow installs from your file manager or browser).
Tag a commit `v1.0` (or any `v*`) to also get a Release with the APK attached.
You can also run the build by hand: Actions > Build APK > Run workflow.

## Security check
When the site shows its check, the app opens it in a WebView. Solve it by hand.
The window closes itself once the real page loads (or tap Done), and the download continues.
Cookies are shared between the WebView and the downloader, so nothing is copied or pasted.

## If the website changes
All site-specific parsing is in `app/src/main/java/app/ranobesdl/Ranobes.kt`:
- `parseNovel`: title, author, cover, chapter-list link
- `parseListPage`: chapter links and page count
- `parseChapter`: chapter title and text
- `isChallenge`: how the security check is detected

## Notes
- Keep the app open while downloading (the screen stays awake). Chapters are cached, so Cancel and re-run resumes.
- Text only: no inline images, and bold/italics are dropped.
- Local build: open in Android Studio (Koala or newer). Android 10+ (minSdk 29).
