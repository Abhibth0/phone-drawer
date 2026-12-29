# Testing

> **Warning:** `./gradlew connectedDebugAndroidTest` uninstalls the app when it finishes. That deletes its settings **and the Private Vault**. On a phone you use, run the device tests with the `adb` commands below instead.

## Unit tests

```bash
./gradlew testDebugUnitTest
```

85 tests on the Mac's JVM with real temporary files. `FaultyProvider` simulates a full disk, a pulled drive, corrupted writes and a source that changes while being copied.

## Device tests

```bash
./gradlew assembleDebug assembleDebugAndroidTest
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.abhishek.phonedrawer.test/androidx.test.runner.AndroidJUnitRunner
```

Keep the phone unlocked. The tests turn on storage access themselves. Some manufacturers block that, realme and OPPO among them: open the app first and allow full access by hand. The tests work only in `PhoneDrawerTest` on the internal storage, delete that folder afterwards and restore your settings. `PerformanceTest` writes about 1 GB for a moment.

| Class | Tests | Covers |
| --- | --- | --- |
| `MigrationTest` | 1 | Database 1 to 2 keeps user data |
| `ParsersOnDeviceTest` | 4 | Patterns and office formats on Android's own engines |
| `DeviceStorageTest` | 10 | Copy, move, trash, ZIP, folder colors, MediaStore, Keystore, permissions |
| `AppUiTest` | 9 | Tabs, Home order, selection, Back, create and delete, search, editor, drawer, theme |
| `PerformanceTest` | 4 | Measurements below |

## Results, 30 December 2026

Device: realme RMX5107, Android 17 (API 37), 8 GB RAM.

| Check | Result |
| --- | --- |
| Unit tests | 85 of 85 passed |
| Device tests | 28 of 28 passed |
| Lint | 0 errors, 40 warnings (newer library versions and style) |
| Debug APK, release APK, bundle | Built. Release APK 4.6 MB, unsigned |

### Critical data safety tests

| # | Case | Result | Where |
| --- | --- | --- | --- |
| 1 | Drive disconnected during a move | Original intact | JVM, simulated |
| 2 | Not enough space | Stops before writing, nothing damaged | JVM, simulated |
| 3 | Process killed during a transfer | `kill -9` in a 1.5 GB copy: original intact, retry finished, SHA-256 identical, no leftovers | Phone |
| 4 | Customized folder renamed or moved | Keeps color and icon | Phone |
| 5 | Restore when the name is taken | Conflict detected, nothing overwritten | Phone |
| 6 | Archive with unsafe paths | Entries rejected | JVM |
| 7 | Storage access revoked while browsing | **Not tested**: this phone does not let `adb` change the permission | |
| 8 | Very large image | 192 megapixels opened, about 72 MB native memory | Phone |
| 9 | Failed vault import | Original kept, nothing left behind | JVM |
| 10 | Airplane mode | Not switched on; the app has no network permission, so it never has a connection | Phone, permission check |

### Performance

| Measurement | Result |
| --- | --- |
| Cold start, release build | 0.37 to 0.40 s |
| Fast scrolling through 800 audio files, release build | 1.4 % janky frames, 95th percentile 13 ms |
| Name search in 100,000 indexed files | 60 ms median |
| Full index of the phone, 2,231 items | 0.65 to 1.3 s |
| Folder with 5,000 files | First files after 80 ms, all after 0.42 s |
| Copy 512 MiB with verification | 1.55 to 1.6 s, 320 to 330 MiB/s, memory unchanged |

Except where noted, these are debug-build figures; the release build is faster. The folder test in the suite now uses 1,500 files, because Android needs 15 ms to create each one.

### Tried by hand on the phone

Every viewer in the debug and the minified release build, the full vault cycle (create, import, preview, lock, wrong PIN, unlock, delete; screenshots stay black), an automation rule (preview, scheduled run, undo), batch rename, paste with a name conflict, duplicates, analyzer, two panes, folder colors, Light, Dark and AMOLED, Hindi.

## Not tested yet

- Android 8 to 16. The code handles their storage rules, but it has only run on Android 17.
- Tablets, foldables, landscape, keyboard, mouse and TalkBack
- SD cards, USB drives and folders added through Android's picker
- Media-only access, and access revoked while the app is open
- Fingerprint and face unlock, app lock
- RAR files: no sample was available, so extraction has never run
- Picture-in-picture, background video sound, headset buttons, wallpaper, drag and drop between panes
- Real files over 1.5 GB
