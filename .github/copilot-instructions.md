- [x] Verify project requirements: native Kotlin Android port of F:/DEV/PicDedup; minimum SDK 28.
- [x] Scaffold the project: Gradle Kotlin DSL, application module, native Android views.
- [x] Customize the project: SHA-256 scanning, review defaults, previews, confirmed safe recycling, restoration.
- [x] Install required extensions: none required.
- [x] Compile the project and run unit tests and Android lint: debug APK built; 20 unit tests pass; lint passes with warnings; device-test APK compiles.
- [x] Create and run VS Code build/test tasks.
- [x] Launch the project: skipped; no connected device, and launching was not requested. Device integration tests remain unexecuted.
- [x] Complete documentation and validation summary.

## Project conventions
- Keep exact-match detection faithful to the reference Python application; never substitute perceptual matching.
- Minimum SDK is 28. Use the Storage Access Framework, not broad storage permissions or raw external paths.
- Hash only same-size candidates using SHA-256 in 1 MiB chunks; check metadata before and after reads.
- Unopened groups keep all copies; apply picture-folder defaults only on first open. At least one copy must remain.
- All file actions require confirmation. Revalidate every copy before cleanup and the kept/unwanted pair before each removal.
- A verified, durable app-private backup and journal must exist before removal. Never fall back to permanent deletion of original files.
- Trash must remain restorable across process death. Never place recovery data in cache or auto-delete it.
- Unit-test core logic with an in-memory MediaStore. Use Android instrumentation for document-provider integration.
- No INTERNET or broad media/storage permission is needed. Cloud providers are intentionally excluded.