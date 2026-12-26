# AAA Naiwa Manager

[![License: AGPL-3.0-only](https://img.shields.io/badge/license-AGPL--3.0--only-c2410c)](LICENSE)
[![Latest release](https://img.shields.io/github/v/release/sslongxx/LxManager)](https://github.com/sslongxx/LxManager/releases)
[![CI](https://github.com/sslongxx/LxManager/actions/workflows/ci.yml/badge.svg)](https://github.com/sslongxx/LxManager/actions/workflows/ci.yml)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3ddc84)](https://developer.android.com)

[简体中文](README.md) | English

AAA Naiwa Manager (repository `LxManager`; Chinese name 「AAA奶蛙管理器」, formerly 「LX管理器」) is an unofficial Android port of the desktop file manager [Arke](https://github.com/Koimsurai/Arke). The interface is written in Kotlin with Jetpack Compose. Core capabilities — sorting, filtering, search, persistent indexing, archive handling, text rendering, and remote access — are reused from the upstream Rust crates (`arke-core`, `arke-formats`, `arke-remote`) and linked into the app through a JNI bridge in `rust/arke-android-bridge`.

- Current version: **0.18.3** (versionCode 36)
- Minimum system version: Android 8.0 (API 26)
- Architectures: arm64-v8a, x86_64
- Downloads: [Releases](https://github.com/sslongxx/LxManager/releases)
- License: AGPL-3.0-only

This project is not affiliated with the upstream Arke project and is maintained independently as a community port.

## Contents

- [Features](#features)
- [Architecture](#architecture)
- [Building](#building)
- [Compatibility and permissions](#compatibility-and-permissions)
- [Known limitations](#known-limitations)
- [Roadmap](#roadmap)
- [Documentation](#documentation)
- [License and acknowledgements](#license-and-acknowledgements)

## Features

### Browsing and organization

- The Storage page lists internal storage, removable SD cards and USB drives, the app-specific directory, and saved network locations. Authorized SAF folders can be opened as well.
- Local paths, SAF documents, and network locations share the `StorageNode` abstraction, so browsing, search, previews, and file operations use the same entry points.
- Multiple tabs and a dual-pane layout. Narrow screens stack the panes vertically; screens 600dp wide or more place them side by side. Each pane navigates, searches, and selects independently, and entries can be copied or moved to the other pane. In dual mode every pane header has its own back button at the top-left, and tapping empty space, the header, or scrolling a pane makes it the active pane. Tablets can enable "dual-pane by default" in Settings (off by default), and a manual toggle is remembered.
- Selection supports long-press to start, tap to toggle, and swipe-to-range: while selecting, swiping left on an entry in list, grid, or photo view selects everything from the last selected entry to that entry.
- Pinned favorites: pin selected files or folders, or the current folder from the overflow menu. Pinned entries stay at the top of the list with a pin badge (and form their own group in photo view); the Storage page shows a pinned shortcuts strip to open or unpin them.
- Staging shelf: collect files and folders across folders without moving the originals. Tap "暂存" (stage) in the selection bar, then open the shelf from the overflow menu or toolbar to copy or move everything into the current folder, remove items, clear the shelf, or jump to an item.
- List, grid, and photo views. The photo view groups items by month and keeps their original aspect ratio; list and grid views show thumbnails by default and can be turned off in Settings.
- View mode and sort order are remembered per folder and inherited from the parent folder when not set.
- Bookmarks, recent locations (up to 30), a hidden-files toggle, and path navigation. Path input accepts absolute paths, `内部存储/…`, volume names, relative paths, and `sftp://`, `https://`, `http://`, or `ftp://` URLs.
- Tabs, per-pane location stacks, selections, dual-pane state, and the hidden-files toggle are persisted and restored after the process is reclaimed by the system.
- SD card and USB drive insertion and removal are detected through the `StorageManager` volume callback on Android 11+ and broadcasts on older versions. Affected views refresh automatically, and invalid locations or previews are closed safely.
- Storage permissions are checked whenever the app returns to the foreground. If a permission is revoked, affected pages fall back to the Storage page and stale clipboard and preview state is cleared.

### Interface and settings

- The top bar is a compact 48dp row: in single-pane mode a back arrow sits at the top-left (a close button while selecting), followed by the folder name and path as two small lines, with the toolbar and overflow button on the right. In dual-pane mode each pane header carries its own back button and title, and the top bar shrinks to a 40dp toolbar-only row. The tab strip and pane headers are tightened to match.
- Colors, typography, corner radii, and interface icons follow upstream Arke: frame / paper / overlay layers, accent-tinted selection, colored file-type icons, and outline interface icons. Settings offers light / dark / gray / follow-system themes and 10 accent colors. The launcher icon and the built-in default wallpaper are custom artwork.
- Wallpaper: a built-in image is shown by default; you can also pick your own image under Settings → Appearance. It is copied into the app-private directory (never uploaded), drawn behind file lists under a paper-colored scrim (clear / medium / soft), and can be changed or restored to default at any time.
- Interface text has four sizes (small 85%, standard 100%, large 115%, extra large 130%) that scale text only, on top of the system font size. List density has three levels (compact / standard / comfortable) that adjust row height, icon size, and grid column width. Thumbnails in lists and grids can be turned off, and the default view can be list, grid, or photo.
- The top-bar toolbar is customizable: Settings → Browsing → top-bar toolbar lets you pick up to four buttons (defaults: search, bookmarks and recents, back to storage, refresh; optional: new folder, path jump, dual-pane mode, hidden files, sort, tasks, trash, settings). The overflow button always stays and its menu holds new tab, new folder, path jump, back to storage, add bookmark, pin to home screen, refresh, dual-pane mode, close current tab, view, show hidden files, sort, plus tasks, trash, and settings.
- Default view, thumbnails, dual-pane by default on tablets, toolbar buttons, full-disk index rebuild, SAF folder authorization, network-location management, and about / release notes live in Settings; hidden files can be toggled both in the menu and in Settings.
- On wide screens (720dp and up, such as tablets in landscape and unfolded foldables) Settings switches to left-hand section navigation (Appearance / Browsing / Tools / About) with content on the right; narrow screens keep a single scrolling column.

### Search and filtering

- In-folder filtering uses `arke-core::filter` and supports `ext:`, `size:`, `dm:`, `type:`, `file:`, `folder:`, and `*` / `?` wildcards. Name matching tries literal, pinyin-initial, and fuzzy matching in that order.
- Local folders use `SearchService` for recursive search, including `content:` searches inside files. SAF folders and network locations are traversed level by level and matched by name.
- Internal storage and removable volumes can be indexed persistently. Indexes are stored in the app's private directory, mapped with mmap at startup, and refreshed incrementally. The search page supports search-as-you-type and manual index rebuilds.
- Background indexing is scheduled with WorkManager: a one-off keep-alive task runs while an in-app scan is in progress, and a periodic refresh runs every 12 hours.
- Search results support keyword highlighting, recent searches (up to 20), and type filters.

### File operations

- Create folders, rename, batch rename (numbering or find-and-replace with live preview), copy, move, move to trash, share, open with another app, view properties (SHA-256 and folder statistics), and compress to zip.
- The built-in trash supports restore, permanent deletion, and emptying. The most recent delete, rename, create, paste, or compress operation can be undone.
- Copy, move, delete, compress, and extract run through an app-level serial task queue kept alive by a `dataSync` foreground service. Notifications show progress and offer cancellation, and the task panel lists running and recent tasks.
- Name conflicts are resolved per item with Keep both, Replace, or Skip, and the choice can be applied to all remaining conflicts.
- Before pasting across folders, the destination is checked against the source subtree to prevent moving a folder into itself.
- Network locations support creating folders, renaming, permanent deletion, renaming within the same server, copying and moving across locations, compressing and uploading, and saving edited text. Remote deletions bypass the trash and require confirmation.

### Text and code editing

- Text, Markdown, configuration files, web pages, and common source code (`FileKind.TEXT`, covering more than 80 extensions plus extensionless files) can be edited directly.
- Local files are saved through a temporary file in the same folder and then replaced; SAF files are overwritten through an output stream; network files are uploaded in full when the output stream is closed.
- UTF-8, UTF-8 with BOM, UTF-16 LE / BE (with or without BOM), and GB18030 are detected automatically. The save encoding can be changed from the toolbar, and the BOM setting is preserved. Binary files are rejected.
- The editor provides line numbers, a monospace font, syntax highlighting for comments, strings, numbers, and keywords, cursor position, a modified indicator, and an unsaved-changes prompt on exit. Word wrap can be toggled and the preference is persisted; when off, the editor wraps at logical lines and numbers those lines.
- Undo and redo are supported, along with find and replace. Continuous typing, backspace, and forward delete are merged within 800 ms, with up to 100 steps and 400,000 characters. Find supports case sensitivity, literal or regular-expression matching (the `.*` toggle), previous / next, replace current, and replace all. Regular-expression replacement supports `$1` group references, and invalid patterns, bad group references, or matching timeouts are reported. Replace all runs in the background and checks whether the text changed.
- Auto-indent carries the current line's indentation to a new line, adds one level after `{`, `(` or `[`, and moves an existing matching closing bracket to the next line. Brackets and quotes are paired: typing a closing bracket or quote skips over an existing pair, and typing an opener over a selection wraps it. Tab inserts one indentation level, and a multi-line selection is indented line by line.
- Read-only files open in read-only mode: text can be selected and copied but not modified. Files larger than 4 MB are not opened in the editor. Syntax highlighting is disabled above 120,000 characters or 4,000 tokens, while editing remains available.

### Previews

| Type | Description |
| --- | --- |
| Text / Markdown / code | Markdown is parsed in blocks; other text keeps line breaks and is highlighted by extension. Rust renders HTML that is displayed in a WebView with scripts and file access disabled |
| Office (OOXML) | docx / docm, xlsx / xlsm, and pptx / pptm are converted to HTML; legacy binary formats only show an explanatory message |
| EPUB | The cover image is extracted, scaled, and displayed |
| Images | Sampled decoding with EXIF orientation, pinch zoom, panning, and double-tap reset; dimensions and camera details are shown at the bottom |
| RAW | 20 formats including CR2, CR3, NEF, ARW, DNG, ORF, RW2, and RAF; the embedded JPEG preview and shooting information are shown |
| SVG | Rendered statically in a WebView with scripts disabled |
| Audio / video | System `VideoView` for video with autoplay; `MediaPlayer` for audio with play, pause, and seek |
| Archives | Hierarchical browsing, preview of archive entries, full extraction, and in-place zip editing (see below) |
| PDF | Built-in "Qingyue" reader ported from [sslongxx/qingyue](https://github.com/sslongxx/qingyue) (MIT): continuous scrolling, 16%–400% pinch zoom, double-tap zoom, page overview, page jump, bookmarks, fast scroll bar, three night modes, fit-to-width, zoom lock, and keep-screen-on; the native page-by-page viewer can be selected in Settings |
| Network locations | Remote files are downloaded to a local cache on demand (reused by size and modification time) before being passed to the matching viewer. Audio, video, sharing, and "Open with" use FileProvider URIs for the cached copy |

### Archives

- Browse and extract zip, 7z, tar, tar.gz, tar.xz, tar.bz2, tar.zst, RAR4 / RAR5, and multi-volume zip, 7z, and RAR archives. Volumes are located automatically in the same folder (`.zip.001`, `.part1.rar`, `.rar` + `.r00`, and so on), and volume suffixes are removed from the extraction folder name.
- Format detection checks file headers first and falls back to the extension.
- Encrypted zip (ZipCrypto / AES) and 7z (including header encryption) prompt for a password when needed and allow retrying after a wrong password. Passwords are kept only for the current archive screen and are never written to disk. Encrypted RAR and the new RAR7 compression algorithms are not supported and produce a clear message.
- Extraction creates a folder with the same name in the archive's directory by default. "Extract to…" opens an in-app folder picker for another local directory, where a folder with the same name is created. Extraction runs in the background with progress notifications and cancellation.
- Inside zip archives, users can create folders, add files (multiple selection supported), rename, and delete entries. Edits rewrite the whole archive atomically: unchanged entries are copied byte for byte, the result is written to a temporary file, verified, and then swapped in. A failed or cancelled edit does not damage the original archive.
- Performance follows upstream and is tuned for phones: zip extraction runs in parallel across available cores (thread safety is decided by `arke-core`). The directory tree of recently listed archives is kept in memory (3 archives, 300,000 entries total, keyed by path, size, and modification time, invalidated after in-place edits), so previewing or extracting another entry does not reread the archive. Extraction and single-entry reads use a 256 KB buffer, and reading compressed tar data adds a 64 KB buffer.
- When creating a zip, already-compressed extensions are stored as-is; other files are sampled with the first 64 KB at the fastest level and stored instead of deflated when the saving is under 5%. The output buffer is 128 KB and progress is reported every 512 KB.
- Browsing is capped at 20,000 entries and previews of archive entries at 128 MB. SAF archives up to 64 MB are streamed to a cache file with a 256 KB buffer and opened read-only without loading the whole archive into memory; archives on network locations are cached locally and opened read-only as well.
- All decoders are implemented in pure Rust without external command-line tools or other apps.

### Network locations

- Supports SFTP (password login), WebDAV (HTTPS / HTTP), and FTP. A connection stores a name, protocol, host, port, username, password, and starting folder.
- Connections can be added, edited, and removed from Settings → Tools → Network locations; the Storage page also lists saved connections and an "Add network location" entry.
- The host key fingerprint is confirmed on the first SFTP connection. If the fingerprint changes, a warning requires explicit confirmation. Trusted keys are stored in `files/remote/known_hosts`.
- FTP and WebDAV over HTTP are unencrypted; the first connection requires a second confirmation, after which the connection is not prompted again.
- When "Remember password" is selected, the password is encrypted with an AES-256-GCM key in Android Keystore. Otherwise it is kept only for the current session.
- The app accesses the network only when the user opens a network location. There is no background upload or other network activity.

### System integration

- Files, multiple files, or plain text shared from other apps can be sent to Arke and saved to `下载/Arke` (or the app-specific directory when storage permission is not granted) through the task center.
- Arke can be chosen as an "Open with" target: supported types open directly in the viewer; for unsupported types, `content://` URIs are saved to the receive directory and `file://` URIs open the containing folder.
- Local folders can be pinned as home screen shortcuts that open the folder directly.

## Architecture

```
app/src/main/java/com/arke/android/
  MainActivity.kt            Single activity: intent routing, permission checks, session saving
  ui/                        Jetpack Compose UI
    browser/                 Tabs / dual pane, navigation, selection, menus, search, remote flow
    preview/                 Preview dispatch and document, image, media, RAW / SVG, archive views
    preview/pdf/             Qingyue PDF reader
    editor/                  Text / code editor, line numbers, highlighting, find and replace
    settings/ theme/ icons/ trash/ tasks/
  core/
    storage/                 StorageNode (local / SAF / RemoteNode), volume hot-plug, trash
    remote/                  Remote URL helpers, connection store and Keystore encryption, native wrapper
    files/                   File names and types, search queries, batch rename, ZipCreator,
                             text codec, syntax tokens, find / replace, undo / redo
    prefs/                   Settings, per-folder view memory, bookmarks, recent, session
    index/ media/ intent/ task/  Background index, thumbnails, system intents, task center
  nativebridge/              ArkeNative (JNI wrapper and JSON parsing), NativeModels

rust/arke-android-bridge/
  src/lib.rs                 JNI exports (38 symbols in total)
  src/catalog.rs             Sorting, filtering, search
  src/index.rs               Persistent full-device index
  src/preview.rs             Text / code preview HTML
  src/editor.rs              Editor syntax highlighting (UTF-16 offsets)
  src/formats.rs             Office / EPUB cover / archive listing HTML / image info / RAW
  src/archive.rs             Archive listing, extraction, single-file reads, zip edits
  src/archive/extra.rs       tar.xz / bz2 / zst and RAR4 / RAR5 decoding, volumes
  src/remote.rs              Remote sessions, WebDAV / FTP transport, known_hosts, error codes

Upstream dependencies (cargo git, pinned rev 5336b7c2c0c8b4e9ecea9019e949df6c61feb747):
  arke-core, arke-formats, arke-remote
```

- Kotlin and Rust communicate through 38 JNI functions that return JSON strings. Failures are reported with stable error codes and localized messages.
- Search uses snapshot polling: a Rust background thread walks the tree and writes a snapshot, and Kotlin polls it every 120 ms, discarding stale results via a `generation` counter. This avoids calling Java from JNI callback threads.
- Theme values and icons are derived from the upstream design specifications in `crates/ui/assets`, `crates/ui/src/theme.rs`, `file_art.rs`, and `crates/core/src/file_look.rs` (SVG converted to Android VectorDrawable). No upstream Rust UI source code is copied.
- Prebuilt `libarke_android.so` binaries for both ABIs are committed under `app/src/main/jniLibs/`, so building the APK does not require Rust or the NDK.

## Building

### Requirements

- JDK 17 or newer
- Android SDK: platform 36, build-tools 36.1.0
- Only when rebuilding Rust: Android NDK 27.3.13750724, Rust 1.100.0 (`rust/rust-toolchain.toml` selects it automatically)

### Debug build

```bash
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk
```

### Release build

Signing configuration is read from `keystore.properties` in the repository root (neither the properties file nor the keystore is committed) or from environment variables:

```properties
storeFile=keystore/arke-release.p12
storePassword=...
keyAlias=Arke Android Key
keyPassword=...
```

The corresponding environment variables are `ARKE_KEYSTORE_FILE`, `ARKE_KEYSTORE_PASSWORD`, `ARKE_KEY_ALIAS`, and `ARKE_KEY_PASSWORD`; they take precedence over `keystore.properties`.

```bash
./gradlew :app:assembleRelease
# Output: app/build/outputs/apk/release/app-release.apk
```

Without signing configuration the release build still compiles but produces an unsigned APK. The official signing key is held by the maintainer. The current keystore uses PKCS12, RSA 4096, with the alias `Arke Android Key`; the same certificate outputs v1 (JAR) + v2 + v3 signatures. Debug and release builds use different signatures, so a device with the debug build installed must uninstall it before installing a release build.

### Rebuilding the Rust bridge

```bash
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME=/path/to/android-ndk
./scripts/build-rust.sh              # builds arm64-v8a and x86_64 by default
# Or through Gradle:
./gradlew :app:buildRust :app:assembleDebug
```

The output replaces `app/src/main/jniLibs/{arm64-v8a,x86_64}/libarke_android.so`.

### Unit tests

```bash
./gradlew :app:testDebugUnitTest     # 117 Kotlin tests
cd rust && cargo test                # 36 Rust tests (no Android dependency)
```

### Installing on a device

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

### Updating upstream Arke

Change the `rev` in `rust/Cargo.toml`, then run `./scripts/build-rust.sh` and `cd rust && cargo test`. After tests pass, build the APK. If upstream changed public interfaces, update the wrappers in `rust/arke-android-bridge` accordingly.

## Compatibility and permissions

| Item | Value |
| --- | --- |
| Minimum Android version | Android 8.0 (API 26) |
| Target Android version | Android 16 (API 36) |
| Application ID | `com.lx.manager` |
| Current version | 0.18.3 (versionCode 36) |
| Upgrading from older versions | Since 0.17.0 the application ID is `com.lx.manager`; uninstall 0.16.1 or earlier first (0.17.0 / 0.18.0 can be updated in place) |
| Supported ABIs | arm64-v8a, x86_64 |

- **Upgrading**: From 0.17.0 the app was named 「LX管理器」, and from 0.18.1 it is named 「AAA奶蛙管理器」 (AAA Naiwa Manager); the repository name `LxManager` and application ID `com.lx.manager` stay unchanged, so 0.17.0 / 0.18.0 update in place. Builds up to 0.16.1 used the old `com.arke.android` ID and cannot be installed over; uninstall them first (settings, data, and trash are not migrated).
- **Storage**: Android 11 and later use All Files Access (`MANAGE_EXTERNAL_STORAGE`), enabled by the user in system settings. Android 8–10 request `READ_EXTERNAL_STORAGE` and `WRITE_EXTERNAL_STORAGE`. Without the permission, the app-specific directory and SAF-authorized folders remain usable.
- **Network**: Since 0.13.0 the app declares `INTERNET`, used only when the user adds and opens an SFTP / WebDAV / FTP connection. Local and SAF browsing, previews, compression, and background tasks do not access the network. Manifest merging adds `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, and `RECEIVE_BOOT_COMPLETED` from WorkManager.
- **Foreground service and notifications**: Long-running tasks use a `dataSync` foreground service with progress notifications. Android 13 and later require notification permission.
- **Data storage**: Settings, bookmarks, recent locations, search history, sessions, indexes, thumbnails, and trash are stored in the app's private directory and removed on uninstall. Network connection settings live in SharedPreferences `arke_remotes`, remembered passwords are encrypted via Android Keystore and stored in `arke_remote_secrets`, host keys are stored in `files/remote/known_hosts`, and download cache lives in `cache/remote`.

## Known limitations

### Interface and display

- Interface text size scales text only; icons and list spacing stay fixed. At extra-large (130%) a few fixed-height bars truncate text with an ellipsis.
- List density and interface text size do not change the display size of images, PDFs, or videos in previews.

### Network locations

- Only SFTP (password login), WebDAV (HTTPS / HTTP), and FTP are supported. SMB, FTPS, SFTP key login, and cloud storage are not supported.
- Directory and file operations call the native layer synchronously per item, so large folders and large files are slow. Single-file uploads and downloads cannot be cancelled, progress is reported per file, and resuming is not supported.
- Remote deletion is permanent and bypasses the trash. Archives on network locations are read-only and must be downloaded before extraction or editing. Saving edited remote text uploads the whole file. Remote search matches names only.
- The download cache in `cache/remote` has no cleanup UI yet.

### Search and indexing

- The persistent index covers local volumes only; SAF folders and network locations are not indexed. The index stores name, size, time, and type, and does not support `content:` search.
- An index holds at most 300,000 entries and skips common build directories. Recursive search returns at most 500 results and scans at most 200,000 entries.
- Folder filtering can lag in folders with hundreds of thousands of entries. SAF and network locations have no fuzzy ranking or content search.

### Text editing

- Find and replace does not highlight all matches. A regular-expression operation is aborted after 600 ms, and at most 2,000 matches are returned.
- Multi-tab editing and hex editing are not available.
- Undo / redo applies only within the current editor screen (up to 100 steps, 400,000 characters) and is cleared when the screen closes.
- Files larger than 4 MB are not opened in the editor; highlighting is disabled above 120,000 characters or 4,000 tokens.
- Legacy code pages such as Big5 and Shift-JIS are not supported and are rejected as unrecognized. Unsaved edits are not part of session restore and are lost if the process is reclaimed.
- Local saves use a temporary file in the same folder, falling back to a direct write on read-only mount points. SAF cannot replace files atomically.

### Previews

- EPUB only shows the cover; legacy Office files (.doc / .xls / .ppt) are not parsed; RAW only shows the embedded preview; SVG has no interactivity or animation.
- The Qingyue PDF reader has no internal link navigation, text search, selection, or copying. Page bitmaps are cached in memory only; SAF documents are copied to the cache; bookmarks and reading position are keyed by document URI and are lost after moving the file.
- Full-page rendering is capped at 64 MB.

### Archives

- Archive creation supports zip only. It chooses between stored and the default DEFLATE level from the extension and a sample test, with no manual compression level, encryption, or volume creation. 7z and tar creation are not supported.
- Encrypted RAR, new RAR7 compression algorithms, and some RAR4 VM filters are not supported.
- In-place editing supports zip only and rewrites the whole archive, which doubles processing time and temporary space for large archives. 7z / tar / RAR editing, writing edited entries back into an archive, moving entries to arbitrary paths, incremental updates, and edit undo are not supported.
- Searching inside archives, image thumbnails inside archives, and selective extraction are not available. Extraction skips existing files without prompting to overwrite or rename.
- Streaming archives (tar variants and RAR) are listed only after the whole directory has been read; the list does not fill in as entries are read. For RAR single-entry extraction, the decoder first unpacks the entire entry into memory, so previewing a very large entry can use a lot of memory.
- SAF archives larger than 64 MB cannot be browsed or extracted directly; archives on network locations cannot be extracted or edited directly.

### Tasks and system integration

- Creating empty files is not exposed in the UI yet, although the underlying node interface supports it.
- Tasks run serially. If the app is force-stopped or killed by the system, interrupted tasks are not resumed; the next launch only reports them.
- A task waiting for a name-conflict answer blocks the queue until it receives one.
- Volume monitoring only runs while the app process is alive. On Android 8–10, removable volumes are all labeled "可移除存储".
- Only local folders can be pinned to the home screen; SAF folders cannot. Whether the launcher shows a confirmation prompt depends on the launcher.
- "Open with Arke" previews only supported types directly. External directory URIs (`vnd.android.document/directory`) cannot be opened directly.
- Session restore covers tabs, paths, selections, dual-pane state, and the hidden-files toggle, but not search state, dialogs, or previews.
- Permission revocation is checked when returning to the foreground or reopening the app. If the system kills the process, the state after restart applies.
- Background indexing may be delayed by battery optimization and Doze.
- `Android/data` and `Android/obb` cannot be read even with All Files Access due to scoped storage restrictions.
- Computing SHA-256 and folder statistics in the properties screen can be slow for large folders.

## Roadmap

Versions 0.10 through 0.15 delivered the Android foundation (task center, system integration, hot-plug, permission revocation, session restore, background indexing), text and code editing, archive improvements, network locations, editor depth, archive performance alignment, and interface / tablet adaptation. Future work follows the "complete functionality first, then refine" plan:

1. Further editor work: multi-tab and hex editing, legacy code pages, very large files, and large-folder performance.
2. Archive improvements as needed: streaming directory listings, 7z / tar creation, encrypted and multi-volume creation, incremental zip updates, encrypted RAR, in-archive search, thumbnails, and selective extraction.
3. Network location details: SMB, SFTP key login, transfer progress and cancellation, resuming, and cache cleanup.
4. Other refinements: EPUB body text, legacy Office, RAW thumbnails, SAF indexing, localizations, and an in-app license screen.

See [CHANGELOG.md](CHANGELOG.md) for the full history.

## Documentation

| Document | Content |
| --- | --- |
| [CHANGELOG.md](CHANGELOG.md) | Changes, fixes, and limitations by version |
| [NOTICE](NOTICE) | Upstream Arke copyright notice and summary of changes |
| [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) | Third-party components and licenses (Chinese) |
| [docs/mt-comparison.md](docs/mt-comparison.md) | Feature comparison with MT Manager, gaps and schedule (Chinese) |
| [docs/archive-comparison.md](docs/archive-comparison.md) | Archive feature comparison with MT Manager and WinRAR (Chinese) |
| [README.md](README.md) | 简体中文说明 |

## License and acknowledgements

- This project is distributed under **AGPL-3.0-only**. The full license text is in [LICENSE](LICENSE). Modified distributions must retain the copyright notice and state the changes.
- The upstream project [Koimsurai/Arke](https://github.com/Koimsurai/Arke) (AGPL-3.0) provides `arke-core`, `arke-formats`, and `arke-remote`, as well as the design specifications and icon assets on which the interface is based. See [NOTICE](NOTICE) for the summary of changes.
- The "Qingyue" PDF reader is ported and adapted from [sslongxx/qingyue](https://github.com/sslongxx/qingyue) (MIT).
- Other third-party components and their licenses are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
