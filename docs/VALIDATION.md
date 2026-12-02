# Validation

Validated on 2026-11-29 using Windows, JBR 21.0.11, Android SDK Platform 35, Android Gradle Plugin 8.13.2, Kotlin 2.2.10, and Gradle 8.13.

## Completed

- Debug application APK assembled successfully.
- 20 JVM unit tests passed, with no failures, errors, or skipped tests.
- Android lint completed with **zero errors**. Remaining warnings concern the deliberately pinned toolchain/target versions, English-only programmatic labels, and custom touch interactions. No lint baseline disables error checks.
- Android instrumentation APK compiled successfully. Five device-side tests cover startup, local SAF scan/recycle/restore, provider refusal, incomplete backups, and conflict-safe restoration.
- VS Code build/test tasks executed successfully.
- Editor diagnostics report no errors.

## Not yet validated on a device

No device was attached when checked with Android Debug Bridge. No emulator was started or user files modified.

Before distributing, run **PicDedup: Device tests** on Android 9 (SDK 28) and a current Android version. Then manually validate real local-storage and SD-card providers:

1. Scan a disposable folder containing matching and nonmatching media, empty files, nested folders, and unsupported preview codecs.
2. Cancel during discovery and hashing; confirm no file changes.
3. Check first-open picture-folder defaults, unopened-group protection, last-copy protection, markers, and all-groups confirmation.
4. Check portrait, landscape, large fonts, accessibility, pane resizing, rotation, and stale preview cancellation.
5. Recycle disposable duplicates and restore them; verify bytes independently.
6. Force-stop after staging/ready/recycled journal writes and restart. Originals must remain when backup fails; a verified backup must remain after any successful removal.
7. Inject provider refusal, revoked URI permission, low internal storage, missing originals, same-name restore conflicts, and metadata/content changes. Cleanup must stop and report partial results.
8. Empty only disposable test backups after explicit confirmation.

## Scope

This is a native port, not an embedded Python interpreter. SHA-256 detection, supported extension lists, review defaults, navigation, previews, single/bulk confirmed recycling, and validation rules follow the original. Platform-specific differences—SAF restrictions, device-dependent decoders, in-app recovery storage, and process lifecycle—are documented in the main README. Real device behavior and power-loss durability require the above integration validation; compilation and JVM tests are not substitutes.