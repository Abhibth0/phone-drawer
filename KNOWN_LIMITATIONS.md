# Known limitations

## Set by Android

- `Android/data` and `Android/obb` can't be opened by any app.
- Without full access, only photos, videos and audio are visible, and they are read-only.
- Folders added through Android's picker have no Recycle Bin, no fast moves between providers and no resuming of partial files.
- Android 15+ limits background transfers to six hours a day. The job then stops and can be continued.
- Scheduled rules run when Android allows it, not at an exact time.
- Which videos and audio files play depends on the phone's decoders.
- Creation dates are shown only if the drive records them.

## Formats

- **DOC, XLS, PPT:** not supported, opened in another app. The usual library (Apache POI) is large and depends on desktop Java classes.
- **DOCX, XLSX, PPTX, ODT, ODS, ODP, EPUB:** text, headings and tables only, and labelled as a preview.
- **PDF:** search, text selection and passwords need Android 15.
- **RAR:** extraction only; its license forbids creating RAR files.
- **7Z:** can be created without a password only. Encrypted 7Z files can be opened.
- **Text files over 1.5 MB** open read-only.
- **Rotated photos** are not sharpened from the original file when zoomed in.

## Not built

- Shared-element animation between a thumbnail and the image viewer
- A list of recently played videos; positions are remembered, music has such a list
- Range selection by dragging. Long-press a second file to select everything between.
- Previews of PDF and office files inside the vault; export them first
- Automation rules don't follow a source or destination folder that is renamed
- A folder renamed by another app keeps its color only until Android reports a new file number for it, which depends on the drive

## Security

- PIN and password entries are plain text in memory for a moment, as in every app.
- "Delete originals" after a vault import removes files normally. Flash memory can't be overwritten reliably, so a laboratory might recover traces.
- File names inside encrypted ZIP files stay visible. That is how the format works.

## Before publishing

- Test on more Android versions and devices, see [TESTING.md](TESTING.md).
- Have a native speaker review the Hindi texts.
