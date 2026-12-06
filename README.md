# PicDedup for Android

Native Kotlin port of the Python PicDedup application at https://github.com/reivaxy/PicDedup. Finds **exact duplicate photos and videos**, lets you review every copy, and recycles only confirmed selections. **Minimum Android SDK: 28 (Android 9).** Target/compile SDK: 35.

## Workflow

1. **Choose folder** using the Android system folder picker. Grant access to a local device or SD-card folder.
2. **Scan media** recursively. Cancel at any time; scanning never changes files.
3. Select a duplicate group and tap a file path to preview it. **Checked means keep; unchecked means recycle after confirmation.**
4. Use **Previous / Next**, **Groups**, or the landscape/tablet group list. Wide layouts have a draggable pane divider.
5. **Keep all / mark reviewed** retains the whole group and advances. ● indicates a group ready to recycle; ✓ indicates reviewed.
6. Recycle the current group or all unchecked copies. The confirmation lists every recycled and kept path.
7. Open **Recycle Bin** to restore a backup to its original folder, or explicitly empty the bin.

On first opening a group, copies outside folders named Camera, DCIM, Pictures, or Camera Roll (case-insensitive) are kept. If every copy is inside those folders, the first sorted copy is kept. Unopened groups keep all copies, including during bulk cleanup. Choices survive rotation and navigation, but not a new app process/session. The last folder and wide-layout divider position are persisted.

## Matching and safety

- Identical file bytes, not visual similarity: group by size, then SHA-256 in 1 MiB chunks.
- Same size but different content is not a match. Empty files can match. Extensions are case-insensitive; cross-format copies can match when their bytes are identical.
- Sort groups largest first and copies by normalized path. Physical hard links are excluded when the document provider exposes device/inode identity. Repeated document IDs and cyclic folders are not scanned twice.
- Check file metadata before and after hashing and verify the read byte count. Before cleanup, rehash **all** kept and unwanted copies; before each removal, rehash the retained/unwanted pair again, including after the backup is written.
- Abort on verification/provider errors. Bulk cleanup stops at the first failing group and reports any completed removals. At least one copy always stays checked.
- No network access, analytics, automatic cleanup, or broad filesystem permissions. Cloud and virtual document providers are excluded; download cloud files into a local folder first.
- Keep independent backups and do not concurrently edit, move, or remove files while scanning/recycling. Android document providers do not offer atomic compare-and-delete, so a tiny external-change race cannot be eliminated.

### Android versus Windows recycling

Android does **not** expose a universal Windows-like Recycle Bin for arbitrary folders. This port uses a **recoverable in-app bin on all supported versions**, including SDK 28. Before removing a source copy, it writes an internal backup, fsyncs it, verifies its size and SHA-256, and records an atomic recovery manifest. Interrupted operations may leave both the original and a backup; restoration recognizes an unchanged original and never overwrites different files. There is no permanent-delete fallback for originals.

**Important:** backups occupy internal storage. Recycling does not free total device storage until you explicitly empty the bin. Restore wanted files **before uninstalling the app or clearing app data**, which destroys its private bin. A failed/incomplete backup never permits original removal. Interrupted entries remain visible; incomplete backups cannot be restored but their originals were not removed. Restoring requires the original folder permission and a writable provider; re-select that folder if access was revoked. No original modification time restoration is promised by SAF.

SAF restrictions apply: recent Android versions do not allow choosing the storage root, Download root, Android/data, or Android/obb. Choose an allowed subfolder. Local external-storage, downloads, and media document authorities are supported when they offer tree access. Windows symlink/cloud-placeholder attributes do not exist in SAF; the app does not resolve raw filesystem links, and hard-link identity is best-effort. Some file managers cannot handle **Open selected folder**; the app reports that rather than requesting unrestricted access.

### Formats

Images: JPG, JPEG, JPE, PNG, GIF, BMP, TIF, TIFF, WebP, HEIC, HEIF, AVIF, ICO.

Videos: MP4, M4V, MOV, AVI, MKV, WMV, WebM, MPG, MPEG, MPE, 3GP, 3G2, MTS, M2TS, TS, VOB, OGV, FLV.

All listed formats participate in exact matching. Previews use Android decoders (with EXIF-aware image decoding/fallback and a video frame near 10% duration). **Preview support depends on the Android version and installed codecs**; unlike the Python app’s Pillow/OpenCV plugins, stock Android may not decode TIFF, ICO, older video codecs, or AVIF on older devices. Unsupported previews show a message; matching and safe recycling still work. Images are downsampled for memory safety; previews run on two workers with stale results discarded.

## Build and run

Open this folder as a project in Android Studio, or use the included Gradle wrapper / VS Code tasks. Requires **JDK 17 or 21**, Android SDK Platform 35, and Gradle 8.13 (provided by the wrapper). Android Gradle Plugin 8.13.2; Kotlin 2.2.10.

- Set `JAVA_HOME` to your JDK and `ANDROID_HOME` to your Android SDK, or set the SDK location in Android Studio. The ignored local SDK configuration uses the SDK detected on this machine.
- VS Code: **Terminal → Run Task → PicDedup: Build and test** creates a debug APK and runs unit tests/lint.
- Gradle tasks: `assembleDebug`, `testDebugUnitTest`, `lintDebug`. `connectedDebugAndroidTest` requires a connected emulator/device.
- APK output: [app/build/outputs/apk/debug/app-debug.apk](app/build/outputs/apk/debug/app-debug.apk) after building.
- Run from Android Studio with an Android 9+ emulator or physical device. No broad storage/media runtime permission is required.
- Release signing is intentionally not configured; configure your own signing key before distribution.

The app keeps the screen awake while a scan/file action is active. Operations run off the UI thread and survive rotation; they are not foreground services. Leaving the app may allow Android to kill its process. Scans can be restarted; durable recycle backups remain recoverable after restarting. No persistent scan cache or export is added, matching the original application.

## Tests

The pure Kotlin engine tests cover exact matching, size filtering, empty files, hard-link exclusion, ordering, cancellation, metadata/content changes, truncation, preflight failures, revalidation after backup, partial cleanup, read-only providers, retained-copy protection, defaults, unopened groups, reviewed markers, format parity, and cyclic/erroring discovery. Device-side tests cover startup and a local test document provider for recycle/restore and interrupted backups.
