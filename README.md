<p align="center"><img src="docs/logo.svg" width="112" alt="Phone Drawer logo"></p>

<h1 align="center">Phone Drawer</h1>

<p align="center"><b>Your Files. Your Space.</b><br>
A fast, private file manager for Android that works completely offline.</p>

<p align="center">Created by <b>Abhishek Patel</b> · <a href="mailto:abhipatelbth0@gmail.com">abhipatelbth0@gmail.com</a></p>

---

Phone Drawer lets you browse, organize, open, compress and protect the files on your phone. It is a native app written in Kotlin and Jetpack Compose.

- **Private by design.** The app has no internet permission, so it cannot send your files anywhere. No ads, no accounts, no tracking.
- **Careful with your data.** Files moved to another drive are compared with the original before the original is removed. Deleted files go to a Recycle Bin.
- **Everything in one place.** Photos, videos, music, PDFs, text, code and archives open inside the app.

**Contents:** [Screenshots](#screenshots) · [Features](#features) · [Speed](#speed) · [Technology](#technology) · [Install](#install) · [How to use it](#how-to-use-it) · [Privacy](#privacy-and-security) · [Project status](#project-status) · [Development](#development) · [License](#license)

## Screenshots

| Folders | Two panes | Folder colors | Name conflict |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/folders.png" width="190" alt="A folder list in the light theme"> | <img src="docs/screenshots/dual-pane.png" width="190" alt="Two folders open one above the other"> | <img src="docs/screenshots/folder-color.png" width="190" alt="Choosing a color and symbol for a folder"> | <img src="docs/screenshots/conflict.png" width="190" alt="Dialog shown when a file with the same name exists"> |

| Image viewer | Music player | Code editor | Hindi |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/image-viewer.png" width="190" alt="A picture in the image viewer"> | <img src="docs/screenshots/music.png" width="190" alt="The music player"> | <img src="docs/screenshots/editor.png" width="190" alt="Kotlin code in the editor"> | <img src="docs/screenshots/hindi.png" width="190" alt="Selected files with the app in Hindi"> |

## Features

**Browse and organize**
- Home with Quick Access categories and recent files
- Folders with breadcrumbs, tabs, two panes, and list, grid, compact and detailed views
- Your own color and symbol for each folder, plus favorites and tags
- Batch rename with a live preview
- Search by name, type, size and date, and inside text files

**Copy, move and delete safely**
- A transfer queue with progress, pause, retry and conflict handling
- Interrupted transfers can be retried and continue where possible
- A Recycle Bin that keeps deleted files for 30 days by default

**Open files**

| Type | Support |
| --- | --- |
| Images, videos, music | Built-in viewer and players with subtitles, playlists and an equalizer |
| PDF | Built-in viewer; text search and passwords need Android 15 or newer |
| Text and code | Editor with syntax highlighting, undo and find |
| DOCX, XLSX, PPTX, ODT, ODS, ODP, EPUB | Text preview without the original layout |
| ZIP, 7Z, TAR, GZ, BZ2, XZ | Open and extract; create ZIP, 7Z, TAR, TAR.GZ and GZ |
| RAR | Extract only |

**Clean up and protect**
- Storage Analyzer, Clean Up, Duplicate Finder and Similar Photos
- An encrypted Private Vault with a PIN or password and a recovery code
- Automation rules that sort files for you, with a preview and undo
- File tools: checksum, compare, split and merge, folder sync, hex viewer, APK details

**Make it yours**
- Light, Dark and AMOLED black themes and accent colors
- English and Hindi

[IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) shows what has been tried on a device for each feature.

## Speed

Measured on 30 December 2026 on one phone, a realme RMX5107 with 8 GB RAM and Android 17. Other phones will give other numbers.

| What | Result |
| --- | --- |
| Cold start | 0.37 to 0.40 s |
| Fast scrolling through 800 files | 1.4 % janky frames |
| Name search among 100,000 indexed files | 60 ms (median) |
| Opening a folder with 5,000 files | First files after 80 ms, all after 0.42 s |
| Indexing the phone, 2,231 items | 0.65 to 1.3 s |
| Copying 512 MiB, including the check of the copy | About 1.6 s, 320 to 330 MiB/s |
| Size of the release APK | 4.6 MB |

Start and scrolling were measured with the optimized release build, the rest with the debug build. [TESTING.md](TESTING.md) describes the measurements.

What makes it fast:
- Folders appear in parts, so the first files show before the whole folder is read.
- File names are kept in a local Room database, so a search does not have to walk the storage.
- Nothing reads or writes files on the main thread.
- R8 removes unused code, and a baseline profile lets Android compile the important parts early.

## Technology

| Area | Used |
| --- | --- |
| Language | Kotlin 2.3.21, coroutines and Flow |
| User interface | Jetpack Compose, Material 3, Navigation Compose |
| Architecture | MVVM with separate core, data, domain and feature packages |
| Dependency injection | Hilt 2.61 |
| Database and settings | Room 2.8.5, DataStore 1.3.0 |
| Background work | WorkManager 2.12.0, foreground services |
| Video and music | AndroidX Media3 1.11.2 (ExoPlayer) |
| Images | Coil 3.4.0 |
| Encryption | Google Tink 1.24.0 (AES-256-GCM), Android Keystore, AndroidX Biometric |
| Archives | zip4j, Apache Commons Compress, XZ for Java, junrar |
| Build | Gradle 9.6.0, Android Gradle Plugin 9.4.1, KSP, R8 |
| Tests | JUnit 4, Truth, Turbine, Compose UI tests |

The app runs on Android 8.0 (API 26) and newer and targets API 37. [ARCHITECTURE.md](ARCHITECTURE.md) explains how the parts fit together.

## Install

### Download the app

1. Get `PhoneDrawer-1.0.0.apk` from the [latest release](https://github.com/Abhibth0/phone-drawer/releases/latest). It needs Android 8.0 or newer.
2. Open it on your phone. If Android asks, allow your browser or file app to install apps.

A version you built yourself has a different signing key and must be uninstalled first. That deletes its settings and the Private Vault, so make a vault backup before.

### Build it yourself

**You need**
- [Android Studio](https://developer.android.com/studio) with SDK platform 37 and build tools 36
- An Android phone with USB debugging turned on, or an emulator

**Steps**
1. Clone this repository.
   ```bash
   git clone https://github.com/Abhibth0/phone-drawer.git
   ```
2. Open the folder in Android Studio and wait until the Gradle sync finishes. Android Studio writes the path of your SDK to `local.properties`.
3. Connect your phone and press **Run**.

To install from a terminal instead, use Android Studio's own Java. On macOS:

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
```

```bash
./gradlew installDebug
```

## How to use it

**First start.** Tap **Continue**, then **Allow full access** to manage every folder. With **Allow media only** you see just photos, videos and audio, and cannot change them.

| You want to | Do this |
| --- | --- |
| Find a kind of file | Tap a category under **Quick Access** on **Home** |
| Browse your storage | Open the **Folders** tab and tap **Internal storage** |
| See all actions for a file | Tap the three dots next to it |
| Select several files | Long-press one, then tap others. Long-press a second file to select everything between |
| Copy or move | Choose **Copy** or **Cut**, open the target folder, tap **Paste here** |
| Change a folder's color | Three dots next to the folder, then **Color and icon** |
| See two folders at once | Three dots at the top of a folder, then **Two panes** |
| Get a deleted file back | Open the menu at the top left, then **Recycle Bin** |
| See what fills your storage | Menu, then **Storage Analyzer** or **Clean Up** |
| Hide private files | Menu, then **Private Vault** |
| Sort files automatically | Menu, then **Automation** |
| Change theme or language | Menu, then **Appearance** or **Settings** |

> **Private Vault:** write down the recovery code and keep it safe. If you lose both the code and your PIN or password, nobody can open the files again, not even the developer. Uninstalling the app also deletes the vault, so make a vault backup first.

## Privacy and security

- **No network.** `INTERNET` and the network-state permissions are removed from the final manifest, and tests check this. See [PERMISSIONS.md](PERMISSIONS.md) for every permission and its reason.
- **Vault.** Files are encrypted with AES-256-GCM. PINs and passwords are never stored. The vault does not appear in screenshots.
- **No cloud backup.** Android's cloud backup is switched off for this app.
- **Android's limits are respected.** `Android/data` and `Android/obb` stay closed, as they are for every app.

The full text is in [PRIVACY_POLICY.md](PRIVACY_POLICY.md).

## Project status

Version 1.0.0, available under [Releases](https://github.com/Abhibth0/phone-drawer/releases). It is not on Google Play and has so far run on **one phone only**.

| Check | Result on 30 December 2026 |
| --- | --- |
| Unit tests | 85 of 85 passed |
| Tests on the phone | 28 of 28 passed |
| Lint | 0 errors, 40 warnings |

Not tested yet: Android 8 to 16, tablets, SD cards and USB drives, fingerprint and face unlock, and RAR extraction. [TESTING.md](TESTING.md) has the full list and [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) says what is missing.

## Development

| Task | Command |
| --- | --- |
| Debug app | `./gradlew assembleDebug` |
| Unit tests | `./gradlew testDebugUnitTest` |
| Lint | `./gradlew lintDebug` |
| Release APK, unsigned | `./gradlew assembleRelease` |
| App bundle, unsigned | `./gradlew bundleRelease` |

> **Warning:** `./gradlew connectedDebugAndroidTest` uninstalls the app when it finishes, which deletes its settings and the Private Vault. [TESTING.md](TESTING.md) shows a safe way to run the device tests.

```
app/src/main/java/com/abhishek/phonedrawer/
  navigation/   Activity content, routes, drawer, app lock
  features/     Screens and their view models
  data/         Files, media, search, trash, transfers, vault, music, automation
  domain/       Rules without Android code: rename, cleanup, automation, documents
  core/         Storage, transfer engine, archives, security, database, design system
app/src/test/         Unit tests
app/src/androidTest/  Tests that run on a phone
```

**Making a release**
1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` and add an entry to [CHANGELOG.md](CHANGELOG.md).
2. Create an upload key once and keep it outside this project. In Android Studio: *Build > Generate Signed App Bundle*.
3. Build and sign the bundle there. No key or password belongs in the repository.
4. For Google Play, fill in the All files access declaration. [PERMISSIONS.md](PERMISSIONS.md) has a draft. Google decides about approval.

## Contact

Phone Drawer was created by **Abhishek Patel**. Questions, ideas and bug reports are welcome at [abhipatelbth0@gmail.com](mailto:abhipatelbth0@gmail.com).

## License

Phone Drawer is released under the [MIT License](LICENSE). Copyright © 2026 Abhishek Patel.

The libraries it uses keep their own licenses, listed in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md). RAR support is based on UnRAR code, which may not be used to re-create the RAR compression algorithm.
