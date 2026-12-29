# Architecture

One Gradle module, `app`, split into packages that depend on each other in one direction only:

```
navigation   Activity content, routes, drawer, app lock
features/*   Screens and their view models
data/*       Repositories: files, media, search, trash, transfers, vault, music, automation
domain/*     Rules without Android: rename, duplicates, automation, document parsers, tools
core/*       Storage, transfer engine, archives, security, database, settings, design system
```

View models expose `StateFlow`, screens collect it with the lifecycle, and Hilt provides the singletons. Nothing touches the disk on the main thread.

## Storage

`StorageRef` identifies an item without assuming a path: `Local` (a path), `Document` (a folder granted through Android's picker) or `Media` (a content URI). `StorageProvider` is the interface for all three and `StorageGateway` picks the right one. `LocalStorageProvider` uses only `java.nio`, so the parts that can lose data are tested on a normal JVM with real files.

## Transfers

`TransferEngine` copies one file like this:

1. Check the destination and the free space.
2. Write to a hidden `.phonedrawer-….part` file in the target folder, in 512 KB blocks.
3. Sync it to the medium.
4. Check that the source did not change meanwhile.
5. Read the copy back and compare SHA-256. This is optional for copies and always on for moves between drives.
6. Rename it into place. A file being replaced is set aside first and comes back if this step fails.
7. For a move, delete the source.

Moves within a drive are plain renames. Every step is written to a journal in the database. When the process dies, the job becomes *Interrupted*. A retry skips finished files and continues a partial file only if the source is unchanged, and then compares the whole file.

`TransferManager` runs the queue. `TransferService` is a foreground service of type `dataSync` that keeps the process alive. Android 15+ limits it to six hours a day, after which the job stops cleanly and can be continued.

## Recycle Bin

Items are renamed into `.PhoneDrawerTrash/<id>/content/` on the same drive, next to an `info.json`. The bin therefore still works after a reinstall. Without a database row, the entry is rebuilt from that file.

## Vault

A random master key encrypts everything. It is stored twice: wrapped with the PIN or password (PBKDF2, 210,000 rounds) and an Android Keystore key, and wrapped with the recovery code. Files use Tink's streaming AES-256-GCM with a separate key derived by HKDF and are bound to their id. Names and dates exist only in the encrypted index. Backups use their own password with 600,000 rounds.

## Search

`IndexRepository` keeps file names in Room and reconciles them with the disk at most twice a day, plus after every change the app makes. Without an index, search walks the storage directly. Document text is indexed only when the user turns that on.

## Recent files

Home sorts by MediaStore's `DATE_ADDED`, the time a file appeared on the storage. If Android has no such time for a file, the modification time is shown instead. Files opened in the app are a separate list.

## Database

Room, version 2, schemas in `app/schemas`. `MIGRATION_1_2` is tested on a device. There is no destructive fallback. When the app renames or moves something, `RelocationDao` moves favorites, folder colors, tags, bookmarks and playback positions along.

## Decisions worth knowing

- **Compose BOM 2026.09.00:** newer versions need SDK platform 37.1.
- **Kotlin 2.3.21, Coil 3.4.0:** the newest combination Hilt 2.61 supports.
- **Regular expressions:** Android's engine is stricter than the JVM's; for example, `}` must be escaped. `ParsersOnDeviceTest` guards this.
- **Fixed-width font:** loaded from its file, because some manufacturers replace the `monospace` family.
