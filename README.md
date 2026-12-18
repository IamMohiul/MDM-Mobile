# MDM Mobile — Download Manager for Android

A fast, ad-free download manager for Android, in the spirit of ADM (Advanced Download Manager) and IDM.
It is the mobile companion of the MDM desktop download manager.

- **No browser extension needed:** copy or share a link and MDM takes it.
- **Not a direct file?** The link opens in MDM's built-in browser, and the download is caught right there,
  with the same cookies, user agent and referer. That's why it also works on sites that refuse
  links coming from Chrome.

**[⬇ Download the latest APK](https://github.com/IamMohiul/MDM-Mobile/releases/latest)** · Android 10 or newer · about 2.6 MB · no ads, no trackers · open source ([MIT](LICENSE))

বাংলায় পড়ুন: [README.bn.md](README.bn.md)

---

## Features

### Ways to add a download
| How | What happens |
|---|---|
| **Copy a link, open MDM** | MDM spots the copied link and shows the *Download file info* dialog. |
| **Quick Settings tile "MDM: copied link"** | Copy a link anywhere, pull down the shade, tap the tile. MDM doesn't even need to be open. |
| **Share → "Download with MDM"** | A small dialog opens on top of the app you're in (Chrome, Telegram, …), so you never leave it. |
| **Share → "Open in MDM browser"** | Opens the link in MDM's browser instead. |
| **Open with → MDM** | MDM appears as a choice when Android asks which app should open a link. |
| **Add link button** | Paste a link by hand. |

Every link is checked first:
- **If it's a file,** MDM shows its name, size, resume support and category.
- **If it's a web page,** MDM opens it in its own browser automatically.

### Download engine
- **Multi-connection downloads:** up to 16 connections per file, 8 by default.
  - Connections are opened one by one, and only after the previous one has received data. Some servers ban IPs that open many connections at once; this avoids that.
  - If a server refuses an extra connection, MDM keeps going with the ones that work and tries to add more later.
- **Dynamic splitting:** when a connection finishes early, it takes over half of the largest remaining part, so full speed holds to the end.
- **Resume:** downloads continue where they stopped after a pause, an app restart, a phone reboot or a lost connection.
- **Auto-retry:** network errors are retried, and downloads restart by themselves when the internet comes back.
- **Queue:** up to 5 downloads at the same time (3 by default); the rest wait their turn.
- **Refresh link:** for expired links, like IDM's *Refresh download address*.
  1. Tap the download and choose **Refresh link**.
  2. The original page opens in MDM's browser. Tap the download button there again.
  3. MDM checks it's the same file (by size) and continues from where it stopped.
- **User-agent fallback:** some file servers reject browser user agents; MDM retries as a download manager automatically.
- **Background downloads:** a foreground service keeps downloads running. The notification shows speed, progress and time left, and has a *Pause all* button. When a download finishes, tap its notification to open the file.

### Built-in browser
- **Tabs and pop-up blocking:** pages can't open tabs on their own; links you tap can.
- **Ad blocker:** blocks about 150,000 ad and tracker domains (the [StevenBlack hosts](https://github.com/StevenBlack/hosts) list, updated weekly).
  - Ad pop-up tabs are closed automatically.
  - A page can't redirect you to an ad unless you tapped something.
- **Long-press a link:** *Download link with MDM*, *Open in new tab*, *Copy link*, *Download image*.
- **Media detection:** when a page plays mp4/webm/mp3 files, a video button appears next to the address bar.
- **Files made inside a page:** `blob:` and `data:` files are saved too.
- **Bookmarks, history, desktop-site mode, full-screen video.**
- **Clear browsing data:** removes history, cookies, site storage and cache.

### When to download
- **Wi-Fi only.**
- **Only while charging.**
- **Pause when battery is below X%.**
- **Scheduler:** download only between two times, e.g. 02:00–08:00 for night data packs.
- **Speed limit:** from 128 KB/s to 5 MB/s, shared by all downloads.

If a condition stops being met, running downloads pause. They continue by themselves when it's met again.

### Files
- **Default location:** `Download/MDM/<Category>/`. Categories: Video, Music, Documents, Compressed, Programs, Images, Other.
  - No storage permission is needed.
  - Unfinished files stay hidden from the gallery and file managers until they complete.
- **Custom folder:** you can pick any folder instead (Settings → *Save to*).
- **File names in any language** work, Bengali included.

---

## Install

1. Download `MDM-v1.1.0.apk` from the **[latest release](https://github.com/IamMohiul/MDM-Mobile/releases/latest)**.
2. Open it on your phone. Android may ask you to allow installing apps from your browser or file manager.
3. Open MDM and allow notifications.

### Recommended first-time setup
- **Battery (important on Xiaomi/HyperOS, Samsung, Oppo, Vivo…):** these phones freeze apps when the screen turns off, which stops downloads.
  - MDM shows a yellow card when this applies. Tap it and allow MDM to run in the background.
  - On Xiaomi, also set *Battery saver → No restrictions*.
- **Quick Settings tile:** pull down the shade, tap ✎ (edit), and drag **MDM: copied link** into your tiles.

### Install from a PC with adb

```bash
adb install -r MDM-v1.1.0.apk
```

On Xiaomi phones, enable *Developer options → Install via USB* first.

---

## Build from source

Requirements:
- **Android Studio**, or JDK 17+ and the Android SDK.
- **compileSdk 37**, **minSdk 29**.

```bash
git clone https://github.com/IamMohiul/MDM-Mobile.git
cd MDM-Mobile
./gradlew assembleRelease      # Windows: gradlew.bat assembleRelease
```

- **Output:** the APK is at `app/build/outputs/apk/release/app-release.apk`.
- **SDK path:** create a `local.properties` file with `sdk.dir=/path/to/Android/Sdk` if Android Studio hasn't already.
- **Signing:** release builds are signed with the debug key, so a new build installs over an older one.

### Tech
- **Language and UI:** Kotlin, Jetpack Compose, Material 3.
- **Networking:** plain `HttpURLConnection`, no third-party networking or analytics libraries.
- **Writing files:** MediaStore or the Storage Access Framework, with random-access writes, so several connections write into one file.
- **Saved state:** the download list and settings live in a single JSON file (`kotlinx.serialization`), the same approach as the desktop app.

### Project layout
| Path | What it does |
|---|---|
| `engine/DownloadTask.kt` | Multi-connection engine: ranges, ramp-up, work stealing, resume, retries |
| `engine/Engine.kt` | Queue, pause/resume/delete, refresh link, conditions (Wi-Fi, charger, battery, schedule) |
| `engine/Http.kt` | Link probing (file or page), manual redirects, cookies |
| `engine/Storage.kt` | Writing to Download/MDM or a picked folder |
| `engine/DownloadService.kt` | Foreground service and progress notification |
| `engine/Scheduler.kt` | Scheduler alarms, resume after reboot, speed limiter |
| `browser/BrowserActivity.kt` | In-app browser, download capture, tabs, long-press menu |
| `browser/AdBlock.kt` | Ad and tracker domain blocking |
| `browser/BlobBridge.kt` | Saving `blob:` / `data:` files from pages |
| `ui/` | Download list, add dialog, settings, share/open-with dialog, Quick Settings tile |

---

## Limitations
- **Copied links:** Android only lets the app on screen read the clipboard. Copied links are caught when you open MDM or tap the Quick Settings tile, not silently in the background.
- **Streams:** HLS (`.m3u8`) and DASH streams, YouTube and torrents are not supported yet.
- **POST downloads:** files that a site sends only after submitting a form can't be caught yet.
- **DRM:** protected video (Netflix, Prime, …) can't be downloaded.
- **Android 15+:** background data-sync services may run at most 6 hours a day. After that, MDM pauses downloads; resume them when you like.
- **Scheduler timing:** without the *Alarms & reminders* permission, start/stop times may be off by a few minutes.

## Privacy
MDM has no ads, analytics or accounts.
- **Your files and links:** MDM only connects to the links you give it and the pages you open.
- **One extra connection:** it downloads the ad-block list from GitHub, once a week.

## Contributing
Bug reports, ideas and pull requests are welcome. Please open an [issue](https://github.com/IamMohiul/MDM-Mobile/issues) first for bigger changes.

## License
MDM Mobile is open source under the [MIT License](LICENSE).
You can use, copy, modify and share it freely, including in your own projects; just keep the copyright notice.
