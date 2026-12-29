# Permissions

Read from the release APK with `aapt2 dump permissions`.

| Permission | Why | Asked |
| --- | --- | --- |
| `MANAGE_EXTERNAL_STORAGE` | Show and manage all folders on Android 11+ | First start, optional |
| `READ_EXTERNAL_STORAGE` (to API 32), `WRITE_EXTERNAL_STORAGE` (to API 29) | The same on Android 8 to 10; media on 11 and 12 | First start, optional |
| `READ_MEDIA_IMAGES`, `_VIDEO`, `_AUDIO`, `_VISUAL_USER_SELECTED` | Limited mode: only photos, videos and audio, read-only | If the user picks "media only" |
| `POST_NOTIFICATIONS` | Progress of longer transfers | Once, during the first longer transfer |
| `FOREGROUND_SERVICE`, `…_DATA_SYNC`, `…_MEDIA_PLAYBACK` | Finish transfers and play music in the background | No |
| `REQUEST_INSTALL_PACKAGES` | Open Android's installer from an APK's details | By Android, when used |
| `USE_BIOMETRIC`, `USE_FINGERPRINT` | App lock and vault | When turned on |
| `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Added by Media3 and WorkManager for playback and scheduled rules | No |

## No network

`INTERNET`, `ACCESS_NETWORK_STATE` and `ACCESS_WIFI_STATE` are removed in the manifest with `tools:node="remove"`, so no library can bring them back. A unit test checks the manifest and a device test checks the installed app.

## Places Android blocks

`Android/data` and `Android/obb` are closed to every app, even with full access. Phone Drawer says so instead of trying to get around it.

## Google Play: All files access declaration

Draft for the form:

> Phone Drawer is a file manager. Its core purpose is to let users browse, copy, move, rename, delete, compress and search files of every type in shared storage, on SD cards and on USB drives. The Storage Access Framework and MediaStore do not allow managing arbitrary files and folders across the whole storage. The app works offline, has no internet permission and sends no data anywhere. Users can decline and use a limited, media-only mode.

You will also need a short video of the feature. `REQUEST_INSTALL_PACKAGES` and the `dataSync` service have their own declarations. Google decides about approval; it is not guaranteed.
