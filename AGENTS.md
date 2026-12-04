# AGENTS.md — Handoff, Architecture, Lessons Learned & Roadmap

This repository (`Natanel-Shitrit/call-recorder`) is a fork of [`joroizin/call-recorder`](https://github.com/joroizin/call-recorder) transformed into **Recall**: a privacy-first, **100% offline** Android companion app for **GrapheneOS's native Dialer call recorder** (`Recordings/CallRecordings`), with on-device AI transcription, summarization, and natural-language Smart Search.

---

## 1. Non-Negotiable Privacy & Design Invariants

Preserve these invariants unless the user explicitly asks to change them:

1. **No `android.permission.INTERNET`** in `app/src/main/AndroidManifest.xml`. Audio decoding, Whisper transcription, LLM summarization, and semantic search run strictly on-device with locally imported model files.
2. **No recording / microphone / accessibility / Shizuku permissions.** GrapheneOS's native Dialer handles recording; Recall is read/playback/inspection/AI-notes only (unless the user explicitly opts into a separate VoIP-only flavor later).
3. **GrapheneOS-friendly storage access.** Primary access is via SAF (`ACTION_OPEN_DOCUMENT_TREE` persisted URI for `Recordings/CallRecordings`) with an optional `MediaStore` fallback (`READ_MEDIA_AUDIO` / GrapheneOS Storage Scopes). Never require `MANAGE_EXTERNAL_STORAGE`.
4. **No Google Play Services / AICore dependency.** Everything runs via standard Android APIs + open-source native libraries.
5. **Single native AI model in RAM at a time** (in PR #3). `LlamatikAiEngine` serializes `WhisperBridge` and `LlamaBridge` behind a single `Mutex` and releases one model before loading another so phones do not OOM.
6. **Zero PII in logs.** `DiagLog` and `logcat` must only record technical events (sync counts, audio/AI stages), never phone numbers, contact names, transcripts, or summaries.

---

## 2. Current Branch & PR Status

### Merged into `main`
- **PR #1 (`feat/remove-recorder`)**: Removed upstream `audio/`, `shell/`, `aidl/`, `RecorderAccessibilityService`, `ShizukuAccess`, `Notifications`, `HighQuality`, `CaptureProbe`, Shizuku dependencies, and all recording/microphone/accessibility permissions.
- **PR #2 (`feat/grapheneos-call-recordings`)**: Added `CallRecordingsScanner` (SAF + MediaStore/Storage Scopes), `FilenameParser` + `FilenameParserTest`, expanded `CallInfoResolver`, incremental URI `RecordingStore`, and `PlayerController` with `content://` URI playback, `playFrom(...)`, and `1x / 1.25x / 1.5x / 2x` speed control.
- **PR #5 (`feat/recall-branding-and-icon`)**: Renamed app to **Recall** and added the custom **Recall Search Ring** Adaptive Icon (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`).
- **PR #6 (`feat/recording-metadata`)**: Added `RecordingMetadata.kt` (`RecordingMetadataReader` + `RecordingMetadataFormatter`), `RecordingMetadataTest.kt`, `ic_info.xml`, and the animated Material 3 `RecordingMetadataSheet` (`ModalBottomSheet`) behind each recording's **Info** button.

### Open PRs
- **PR #3 (`feat/local-ai-smart-search`)**: Full on-device AI stack (`com.llamatik:core-android:2.5.2`, `AudioWavDecoder`, `ModelManager`, `TranscriptChunker`, `SummaryParser`, `LocalAiEngine`, `SmartSearchEngine`, `CallProcessingCoordinator`, SQLite chunks/FTS5, AI Notes UI + tap-to-seek transcript + Smart Search cards, `AiPipelineParsersTest`, `SmartSearchEngineTest`).
  - *Note for next agent:* When merging or updating PR #3, merge `main` into `feat/local-ai-smart-search` so PR #6's **Info** button and animated `RecordingMetadataSheet` carry forward cleanly into the AI `RecordingsScreen.kt`.

---

## 3. What We Learned About This App (For Next Agents)

### Codebase Philosophy & Architecture
- **Intentionally ultra-lean:** There is no Hilt/Dagger, no Room, no Jetpack Navigation library, and no ViewModel layer. `App` owns singletons (`SettingsStore`, `RecordingStore`, and in PR #3 `ModelManager` + `CallProcessingCoordinator`), exposing `StateFlow`s consumed directly in Compose via `collectAsStateWithLifecycle()`. Follow this lightweight pattern instead of introducing heavy DI/ORM frameworks unnecessarily.
- **Plain SQLite (`SQLiteOpenHelper`):** `RecordingStore` uses `call_notes.db` with explicit transactions and calls `reload()` to publish immutable `List<Recording>` snapshots. Keep schema migrations backwards-safe and preserve existing AI columns during `syncDiscovered(...)` whenever `lastModified` and `sizeBytes` have not changed.
- **Pure-Kotlin separation for testability:** Put parsing, resampling, formatting, chunking, and search ranking into pure-Kotlin objects (`FilenameParser`, `RecordingMetadataFormatter`, `PcmResampler`, `WhisperOutputParser`, `TranscriptChunker`, `SummaryParser`, `SmartSearchEngine`) with zero Android framework calls so they run fast under `./gradlew :app:testDebugUnitTest`.

### GrapheneOS & Android Storage Quirks
- **Prefer `DocumentsContract` over `DocumentFile`:** `CallRecordingsScanner` queries `DocumentsContract.buildChildDocumentsUriUsingTree(...)` in a single ContentResolver cursor (fetching ID, display name, MIME, size, lastModified together). Avoid pulling in `androidx.documentfile` (`DocumentFile.listFiles()` triggers N separate IPC queries per file).
- **GrapheneOS `CallRecordings` paths & naming:** Native Dialer files live under `Recordings/CallRecordings` (occasionally `Recordings/Call Recordings`). Historical GrapheneOS filenames omit incoming/outgoing direction, so `CallInfoResolver` matches recordings against `CallLog` using a window of **120 s before** to **15 s after** (incoming call log timestamps reflect ring start, not call answer / recording start).
- **Audio metadata probing (`RecordingMetadataReader`):** `MediaMetadataRetriever` frequently omits bitrate and channel count on OGG/Opus files. Combine `MediaMetadataRetriever` with `MediaExtractor` audio track `MediaFormat` (`KEY_MIME`, `KEY_SAMPLE_RATE`, `KEY_CHANNEL_COUNT`, `KEY_BIT_RATE`, `KEY_DURATION`) and fall back to `(sizeBytes * 8_000L) / durationMs` for average bitrate when the container omits it.
- **Keep `MediaMetadataRetriever` / `MediaExtractor` / file copies off the main thread:** Always run inside `withContext(Dispatchers.IO)` and always release native resources in `finally` blocks.

### UI & Design Preferences Learned From the User
- **Visual over tabular:** The user strongly prefers modern, scannable Material 3 visuals (e.g., `ModalBottomSheet` with drag handle, hero header + pill badges, 2×2 tonal stat cards, staggered spring/fade entrance animations, `AnimatedContent` crossfades) over plain key-value property lists or bare `AlertDialog`s.
- **Zero clutter or redundant fields:** Do not display raw Android `content://` URIs in user-facing UI, and do not repeat fields already visible on the parent list item (such as phone numbers).
- **Adaptive Icon safe zone:** Keep all foreground vector artwork within ~`0.82` scale centered at `(54, 54)` on the `108×108` Adaptive Icon canvas so neither Circle nor Squircle launcher masks clip outer strokes/sparkles. Always maintain a matching `ic_launcher_monochrome.xml` for GrapheneOS / Pixel themed icons, and use two half-arcs (`A20.5,20.5 0 1,0 ... A20.5,20.5 0 1,0 ...`) instead of a near-360° arc for full circles in Android `VectorDrawable`.

### On-Device AI & Llamatik Lessons (PR #3)
- **Single-dependency AI stack:** `com.llamatik:core-android:2.5.2` (MIT, Maven Central) compiles against Kotlin `2.4.x` and ships `libwhisper.so`, `libllama.so`, and `libllama_jni.so` together — giving Whisper STT, GGUF LLM generation, and GGUF embeddings with zero Play Services and zero NDK build setup.
- **APK size & ABIs:** `libllama_jni.so` is ~40 MB per ABI. PR #3 filters to `arm64-v8a` + `x86_64` (~138 MB debug APK); for Pixel/GrapheneOS release builds, shipping an `arm64-v8a`-only build or ABI splits cuts APK size roughly in half.
- **Whisper audio input format:** `WhisperBridge.transcribeWavSegments` strictly requires a **16 kHz mono 16-bit PCM WAV** file and returns JSON (`{"language":"...","segments":[{"text":"...","t0":0,"t1":1200,"speaker_turn_next":false}]}`). `AudioWavDecoder` decodes any Android audio format via `MediaExtractor` + `MediaCodec` + `PcmResampler`, then deletes the temp WAV in `finally`.
- **Smart Search timestamp attachment:** In `SmartSearchEngine.scoreLexical`, always set `matchedTimestampMs` whenever a transcript chunk matches the query — even if the summary field scored higher overall — so the clickable `Play MM:SS` jump chip is never dropped.
- **JVM unit test gotcha:** `app/build.gradle.kts` enables `unitTests.isReturnDefaultValues = true`, which silently stubs Android's `org.json.*` on the JVM. Any branch parsing JSON in JVM unit tests must keep `testImplementation(libs.org.json)`.
- **ProGuard / R8:** Keep `com.llamatik.core.platform.**` (classes and interfaces like `GenStream`) in `app/proguard-rules.pro` so JNI lookups from C++ do not break in release builds.
- **Real-device runtime benchmarks (`docs/research/ai-runtime-compatibility.md`):** Tested across Pixel 6 (PixelOS 16), Pixel 9 Pro XL (GrapheneOS 17 + Sandboxed Play + full MTE), and Pixel 10 Pro XL (100% de-Googled GrapheneOS 17). Key takeaways: AICore fails on GrapheneOS (`ErrorCode 606`) and merges `INTERNET`; `sherpa-onnx` + Parakeet TDT 0.6B INT8 (4 threads) runs `0.052x–0.181x` RTF (4×–19× real-time); LiteRT-LM runs real **Tensor G5 NPU** (`21.4 tok/s`, `323 MB` app PSS on Gemma 4 E2B, zero GMS/INTERNET) when `useLegacyPackaging = true` and `<uses-native-library>` vendor EdgeTPU libs are declared, while `llama.cpp` remains the best universal CPU GGUF + embedding runtime across older Pixels.
- **`SummaryParser` Markdown-bold gotcha:** Small LLMs often emit `**SUMMARY:**` / `**Key Points:**`; strip surrounding Markdown bold/heading characters before bullet/header matching.

### Git & Workflow Lessons
- **Never delete a stacked PR's base branch before retargeting child PRs:** Deleting a merged PR's branch on GitHub while another open PR targets it will cause GitHub to auto-close the child PR. Always run `gh pr edit <child> --base main` first.
- **Separate project vs. local environment docs:** Track project docs in `AGENTS.md`; keep VM/machine-specific notes strictly in git-ignored `AGENTS.local.md` (excluded via `.gitignore` and `.git/info/exclude`).

---

## 4. Build & Test Notes

- **Prerequisites:** JDK 21 and an Android SDK with API 37 platform + Build-Tools 36/37 (configured via `ANDROID_HOME` or git-ignored `local.properties`).
  *(If present on the current machine, also read git-ignored `AGENTS.local.md` for local VM/toolchain details.)*
- **Standard verification command** (matches `.github/workflows/ci.yml`):
  ```bash
  ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
  ```
- **Output APK:** `app/build/outputs/apk/debug/app-debug.apk`.

---

## 5. Known Gotchas & Near-Term Polish

1. **Verify real GrapheneOS filename samples:** Once real (redacted) filenames from the user's GrapheneOS device are confirmed, add exact regression cases to `FilenameParserTest.kt`.
2. **Sync PR #3 with `main`:** Merge `main` into `feat/local-ai-smart-search` to carry over PR #6's animated `RecordingMetadataSheet` before merging PR #3.
3. **Background survival for long calls (PR #3):** Migrate `CallProcessingCoordinator`'s in-process coroutine queue to AndroidX `WorkManager` with optional *charging-only* / *battery-not-low* constraints + progress notification so long transcriptions survive app backgrounding.
4. **Re-indexing when an embedding model is added later (PR #3):** Extend `enqueueAllUnprocessed()` to also detect already-transcribed calls whose chunks lack embeddings (`embedding == null`) and add a "Re-index Smart Search" action in Settings.
5. **Hardware acceleration tuning (PR #3):** Expose optional settings for `LlamaBridge` `gpuLayers` and CPU thread count once benchmarked on target Pixel hardware.

---

## 6. Ideas & Roadmap for Next Agents

### High-Value Next Features
1. **Speaker Separation / Diarization ("You" vs. "Caller")**
   - `WhisperBridge.transcribeWavSegments(..., diarize = true)` already outputs `speaker_turn_next` for tinydiarize (`*-tdrz`) models.
   - For stereo recordings, comparing left/right channel RMS per segment gives free speaker attribution.
   - Render transcripts as alternating chat bubbles in `RecordingsScreen`.

2. **"Ask My Calls" (Local RAG Q&A across call history)**
   - Feed top 5–8 `SearchHit` chunks from `SmartSearchEngine` into `LlamaBridge.generateWithContext(...)` with explicit `[Call #id @ MM:SS]` citations, showing a synthesized answer above search results with clickable timestamp jumps.

3. **Structured Action Item & Entity Extraction**
   - Extract dates/appointments, addresses, prices, and follow-ups via `LlamaBridge.generateJsonWithContext`, rendered as 1-tap action chips (**Add to Calendar**, **Copy**, **Open in Maps**).

4. **Auto-Tagging, Smart Categories & Favorites**
   - Assign 1–3 concise tags (`Work`, `Medical`, `Finance`, `Delivery`, `Family`, `Important`), allow starring/pinning calls, and add filter chips at the top of `RecordingsScreen`.

5. **Contact History Timeline & Pre-Call "Catch-Up" Brief**
   - Tapping a contact opens their chronological call timeline plus an on-demand local LLM brief summarizing the last 3–5 calls before calling back.

### Quality-of-Life & Privacy Enhancements
6. **Upgraded Audio Player (`PlayerController.kt` + `RecordingsScreen.kt`)**
   - Add `±10s` skip buttons, lightweight amplitude waveform scrubber, and optional skip-silence.

7. **Markdown Export & "Keep Notes, Purge Audio"**
   - Export call metadata + summary + key points + timestamped transcript to `.md` via `CreateDocument("text/markdown")` (great for Obsidian / Logseq / Nextcloud Notes).
   - Optionally archive text notes when the underlying audio file is deleted from `Recordings/CallRecordings` to save phone storage.

8. **Encrypted Local Database (Optional)**
   - Wrap `call_notes.db` with SQLCipher + Android Keystore-backed key if transcripts/summaries should be encrypted independently of OS file-based encryption.

9. **Optional VoIP-Only Recording Flavor (Only If Requested Later)**
   - Keep the default GrapheneOS APK permission-minimal; if VoIP recording is ever wanted later, isolate it in a separate opt-in build flavor referencing `upstream/main`.
