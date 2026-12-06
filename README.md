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

## Illustrated guide

These captures use two generated copies of a demo image. The Android folder picker follows the phone's language (French here); the app controls are in English. Status/navigation bars are cropped, and the Recycle Bin capture shows only the demo entry. Click an image to view it at full size.

### 1. Choose a folder and scan

Tap **Choose folder**, navigate to a local folder, then tap **Use this folder** (**UTILISER CE DOSSIER** in the capture) and allow access. Choose a subfolder, not the storage or Download root. Back in PicDedup, tap **Scan media**. Its subfolders are included; **Cancel scan** stops scanning without changing files.

| Choose the folder | Start the scan |
| --- | --- |
| <a href="docs/screenshots/01-choose-folder.png"><img src="docs/screenshots/01-choose-folder.png" alt="Android folder picker showing the demo folder, Archive and Camera subfolders, and Use this folder button" width="320"></a> | <a href="docs/screenshots/02-scan-media.png"><img src="docs/screenshots/02-scan-media.png" alt="PicDedup with the demo folder selected and Scan media ready" width="320"></a> |

### 2. Review copies and preview the selected file

The scan summary reports media files, duplicate groups, and redundant bytes. Use **Groups** or **Previous / Next** to navigate. Tap a file name or path to preview that copy. **Checked Keep means retain; unchecked means recycle only after confirmation.** In this example, the Archive copy stays and the Camera copy is unchecked by the first-open defaults. Always review those choices; at least one copy must remain checked.

Scroll down to see the preview details and action buttons on a portrait phone. **Keep all / mark reviewed** retains every copy and advances without recycling anything.

| Review the keep checkboxes | Scroll to preview and actions |
| --- | --- |
| <a href="docs/screenshots/03-review-copies.png"><img src="docs/screenshots/03-review-copies.png" alt="One duplicate group with the Archive copy checked, the Camera copy unchecked, and a demo image preview" width="320"></a> | <a href="docs/screenshots/04-preview-actions.png"><img src="docs/screenshots/04-preview-actions.png" alt="Demo image preview, selected file details, Keep all and recycle action buttons" width="320"></a> |

### 3. Confirm recycling, or restore a backup

Tap **Recycle unchecked copies…** for the current group, or **Recycle all unchecked copies…** for all groups with unchecked copies. Check both the **RECYCLE** and **KEEP** lists in the confirmation. Tap **Cancel** to change your choices, or **Recycle** to create verified internal backups before removing the unwanted copies. Unopened groups keep all copies during bulk cleanup.

Open **Recycle Bin**, find the wanted backup, tap **Restore to original folder**, and confirm **Restore**. Rescan afterward to update the duplicate list. **Empty bin…** permanently removes backups; use it only when they are no longer needed. Restore wanted files before uninstalling or clearing app data. Recycling alone does not free total device storage while its backup remains in the bin.

| Verify what will be recycled and kept | Restore from the in-app bin |
| --- | --- |
| <a href="docs/screenshots/05-confirm-recycle.png"><img src="docs/screenshots/05-confirm-recycle.png" alt="Recycle confirmation listing the Camera demo copy under RECYCLE and the Archive demo copy under KEEP" width="320"></a> | <a href="docs/screenshots/06-restore-backup.png"><img src="docs/screenshots/06-restore-backup.png" alt="Cropped Recycle Bin view showing the demo backup and Restore to original folder button" width="320"></a> |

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
