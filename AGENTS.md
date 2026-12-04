# AGENTS.md — Handoff, Architecture & Roadmap

This repository (`Natanel-Shitrit/call-recorder`) is a fork of [`joroizin/call-recorder`](https://github.com/joroizin/call-recorder) transformed into **Recall**: a privacy-first, 100% offline Android companion app for **GrapheneOS's native Dialer call recorder** with on-device AI transcription, summarization, and natural-language Smart Search.

---

## 1. Non-Negotiable Privacy & Design Invariants

Preserve these invariants unless the user explicitly asks to change them:

1. **No `android.permission.INTERNET`** in `app/src/main/AndroidManifest.xml`. All audio decoding, Whisper transcription, LLM summarization, and semantic search run strictly on-device with locally imported model files.
2. **No recording / microphone / accessibility / Shizuku permissions.** GrapheneOS's native Dialer handles recording; this app is read/playback/AI-notes only (unless the user later opts into an optional VoIP-only recorder).
3. **GrapheneOS-friendly storage access.** Primary access is via SAF (`ACTION_OPEN_DOCUMENT_TREE` persisted URI for `Recordings/CallRecordings`) with an optional `MediaStore` fallback (`READ_MEDIA_AUDIO` / GrapheneOS Storage Scopes). Never require `MANAGE_EXTERNAL_STORAGE`.
4. **No Google Play Services / AICore dependency.** Everything runs via standard Android APIs + open-source native libraries (`com.llamatik:core-android`).
5. **Single native AI model in RAM at a time.** `LlamatikAiEngine` serializes `WhisperBridge` and `LlamaBridge` behind a single `Mutex` and releases one model before loading another so phones don't OOM.

---

## 2. Summary of Changes Made in This Fork

### Removed (Upstream Recording Engine)
- Deleted `app/src/main/java/io/github/joroizin/callrecorder/audio/` (`CallRecorder`, `DirectMixer`, `DirectRecorder`, `GainProcessor`, `M4aWriter`) and unit tests (`DirectMixerTest`, `GainProcessorTest`, `RetentionTest`).
- Deleted `app/src/main/java/io/github/joroizin/callrecorder/shell/` (`CaptureStream`, `PlaybackCapture`, `ShellCaptureService`), `app/src/debug/.../CaptureProbe.kt`, and `app/src/main/aidl/`.
- Deleted `service/RecorderAccessibilityService.kt`, `service/ShizukuAccess.kt`, `service/Notifications.kt`, `ui/HighQuality.kt`, `res/xml/accessibility_service.xml`, `ic_mic.xml`, `ic_stop.xml`.
- Removed `shizuku-api` / `shizuku-provider` dependencies and `aidl = true` from `gradle/libs.versions.toml` and `app/build.gradle.kts`.
- Stripped `RECORD_AUDIO`, `BIND_ACCESSIBILITY_SERVICE`, `FOREGROUND_SERVICE*`, `WAKE_LOCK`, `READ_PHONE_STATE`, and Shizuku permissions from `AndroidManifest.xml`.

### Added / Refactored

#### Data & GrapheneOS Sync (`app/src/main/java/io/github/joroizin/callrecorder/data/` & `service/`)
- **`CallRecordingsScanner.kt`**: Discovers audio files from GrapheneOS's `Recordings/CallRecordings` via:
  1. Persisted SAF tree URI (`DocumentsContract.buildChildDocumentsUriUsingTree`, recursive up to depth 2), pre-hinted to `primary:Recordings/CallRecordings`.
  2. Optional MediaStore fallback (`RELATIVE_PATH LIKE 'Recordings/CallRecordings%' OR 'Recordings/Call Recordings%'`).
  - Probes duration via `MediaMetadataRetriever` when missing and enriches each entry with `CallInfoResolver`.
- **`FilenameParser.kt`**: Heuristic parser for GrapheneOS / AOSP Dialer / Pixel recording filenames (timestamps, phone numbers, contact name hints, optional incoming/outgoing tokens, audio extension/MIME filtering).
- **`service/CallInfoResolver.kt`**: Reused & expanded to cross-reference recording timestamps against `CallLog` (to fill in incoming/outgoing direction + number) and exposed `contactName(context, number)` directly for filename-parsed numbers.
- **`RecordingStore.kt`**: SQLite store (`call_notes.db`) with:
  - `recordings` table: `uri` (unique), `file_name`, `mime_type`, `started_at`, `duration_ms`, `direction`, `number`, `name`, `size_bytes`, `last_modified`, `ai_status`, `ai_error`, `language`, `transcript`, `segments_json`, `summary`, `key_points`.
  - `transcript_chunks` table: `recording_id`, `chunk_index`, `start_ms`, `end_ms`, `text`, `embedding` (L2-normalized IEEE-754 little-endian `FloatArray` BLOB).
  - `recordings_fts` FTS5 virtual table (with graceful fallback).
  - `syncDiscovered(...)` performs incremental sync without wiping existing AI transcripts/summaries on unchanged files, and removes rows whose source file disappeared.
  - Pure-Kotlin `SegmentJson` and `VectorCodec` helpers.
- **`SettingsStore.kt`**: Stores SAF tree URI + display label, `useMediaStoreScan`, local model file paths & names (`whisper`, `llm`, `embed`), `TranscriptionLanguage` (`AUTO`, `ENGLISH`, `HEBREW`, `SPANISH`, `FRENCH`, `GERMAN`, `ARABIC`, `RUSSIAN`), `autoProcessNewCalls`, and `hideSetupHints`.

#### On-Device AI Pipeline (`app/src/main/java/io/github/joroizin/callrecorder/ai/`)
- **`AudioWavDecoder.kt`**: Decodes any Android-supported audio URI (`.m4a`, `.ogg`, `.opus`, `.amr`, `.wav`, `.mp3`, `.3gp`) via `MediaExtractor` + `MediaCodec` and uses pure-Kotlin `PcmResampler` (stereo→mono downmix, linear resample to 16 kHz PCM16, 44-byte RIFF/WAVE header) to produce temporary WAV input for Whisper.
- **`ModelManager.kt`**: Copies user-selected local model files via `ACTION_OPEN_DOCUMENT` into `filesDir/models/<slot>_<name>` so native C++ engines can `mmap` them directly, replacing old files in the same slot.
- **`TranscriptChunker.kt`**:
  - `WhisperOutputParser`: parses JSON from `WhisperBridge.transcribeWavSegments` (`{"language":"...","segments":[{"text":"...","t0":0,"t1":1200,"speaker_turn_next":false}]}`).
  - `TranscriptChunker`: splits timestamped segments into overlapping retrieval chunks (`~420` chars, 1-segment overlap) preserving `startMs`/`endMs`.
- **`SummaryParser.kt`**: Builds multilingual summarization prompts (instructing the LLM to reply in the **same language** as the call with `SUMMARY:` + `KEY_POINTS:`), truncates very long transcripts head+tail (`prepareContext`), strips `<think>...</think>` blocks, and parses output with graceful fallbacks.
- **`LocalAiEngine.kt`**: Defines `AiEngine` interface + `LlamatikAiEngine` wrapping `com.llamatik:core-android:2.5.2` (`WhisperBridge` + `LlamaBridge`). Supports transcription, summarization, batch/query embeddings, and LLM keyword expansion.
- **`SmartSearchEngine.kt`**: Hybrid natural-language search combining:
  - Unicode-aware lexical scoring across caller name/number, summary, key points, and timestamped chunks (with English + Hebrew stop-word filtering and lightweight prefix stemming).
  - Semantic cosine similarity over stored chunk embeddings when an embedding model is configured.
  - Reciprocal Rank Fusion (RRF) returning `SearchHit(recording, score, reason, snippet, matchedTimestampMs)`. Always attaches `matchedTimestampMs` whenever a transcript chunk matches.
- **`CallProcessingCoordinator.kt`**: Serialized background queue (`Channel` + `Dispatchers.IO`) coordinating folder sync, Whisper → LLM → Chunk/Embed processing, `StateFlow<ProcessingUiState>`, and two-stage `smartSearch(...)`.

#### UI (`app/src/main/java/io/github/joroizin/callrecorder/ui/`)
- **`Setup.kt`**: GrapheneOS setup checklist (SAF folder picker + Storage Scopes option, optional Call Log/Contacts enrichment, optional AI models link).
- **`PlayerController.kt`**: Plays `content://` URIs via `MediaPlayer`, supports `playFrom(context, id, uri, seekMs)` and playback speed cycling (`1x / 1.25x / 1.5x / 2x`).
- **`RecordingsScreen.kt`**:
  - Top bar with Sync, Smart Search (two-stage: instant lexical + 350 ms debounced semantic/AI search), and Settings.
  - Live AI processing banner.
  - Smart Search result cards with match badges (`Semantic match`, `Transcript`, `Summary`, `Caller`), snippets, and clickable `Play MM:SS` jump chips.
  - Day-grouped recording rows showing inline summary previews, detected language code, expandable player bar, AI Notes card (summary + key points + tap-to-seek interactive transcript highlighting the currently spoken segment), Copy Notes (Markdown), Share, Save Copy, and Delete (delete file vs. remove note only).
- **`SettingsScreen.kt`**: GrapheneOS folder picker & scan button, 3 offline model import slots (Whisper, LLM, Embeddings) with file sizes & recommended model names, language selector, auto-process toggle, "Process all unprocessed calls" button, Setup card, updated Privacy section, and Diagnostic log.
- **Branding & Adaptive Icon**: App renamed to **Recall** with a custom **Recall Search Ring** Adaptive Icon (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml` for Material You themed icons).

### Unit Tests Added (`app/src/test/java/io/github/joroizin/callrecorder/`)
- `data/FilenameParserTest.kt`
- `ai/AiPipelineParsersTest.kt`
- `ai/SmartSearchEngineTest.kt`

---

## 3. Build & Test Notes

- **Prerequisites:** JDK 21 and an Android SDK with API 37 platform + Build-Tools 36/37 (configured via `ANDROID_HOME` or git-ignored `local.properties`).
  *(If present on the current machine, also read git-ignored `AGENTS.local.md` for local VM/toolchain details.)*
- **Standard verification command** (matches `.github/workflows/ci.yml`):
  ```bash
  ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
  ```
- **Output APK:** `app/build/outputs/apk/debug/app-debug.apk`.
- **ProGuard / R8:** `app/proguard-rules.pro` keeps `com.llamatik.core.platform.**` so JNI bridges and callbacks aren't stripped in release builds.
- **Test dependencies:** `testImplementation(libs.org.json)` is included because Android's JVM unit-test stub returns defaults for `org.json.*`.

---

## 4. Known Gotchas & Near-Term Polish for Next Agents

1. **Verify real GrapheneOS filename samples:** `FilenameParser.kt` covers the common AOSP/GrapheneOS patterns (`YYYYMMDD_HHMMSS_<number>`, `Call recording ...`, etc.), but once the user provides 1–2 real filenames from their device's `Recordings/CallRecordings`, add exact regression tests to `FilenameParserTest.kt`.
2. **APK size (`arm64-v8a` split):** `app/build.gradle.kts` currently sets `abiFilters += listOf("arm64-v8a", "x86_64")` (~138 MB debug APK because `libllama_jni.so` is ~40 MB per ABI). For Pixel/GrapheneOS release builds, splitting by ABI (`splits { abi { ... } }`) or shipping `arm64-v8a`-only cuts APK size roughly in half.
3. **Background survival for long calls:** `CallProcessingCoordinator` currently runs on an in-process `CoroutineScope(SupervisorJob() + Dispatchers.IO)`. If the OS kills the backgrounded app mid-transcription of a 30-minute call, migrating the queue to **AndroidX `WorkManager`** (with optional *charging-only* / *battery-not-low* constraints + foreground notification) will make long-call processing rock-solid.
4. **Update `README.md`:** `README.md` still describes the upstream recording app (`joroizin/call-recorder`); rewrite it once the user finalizes v1 features and app branding.
5. **Re-indexing chunks when an embedding model is added later:** Currently `enqueueAllUnprocessed()` queues calls missing transcripts or summaries; add a check for calls that have a transcript (`transcript != null`) but no stored embeddings (`chunk.embedding == null`) when `settings.hasEmbedModel` becomes true, plus a "Re-index Smart Search" button in Settings.
6. **Hardware acceleration (GPU / Vulkan / NPU):** `LlamatikAiEngine` currently runs `LlamaBridge` with `gpuLayers = 0` (CPU-only, safest default across devices). Expose an optional setting for `gpuLayers` / thread count if testing on Pixel Tensor/Adreno devices shows speedups.

---

## 5. Ideas & Roadmap for Next Agents

These features were proposed and fit naturally onto the current architecture:

### High-Value Next Features
1. **Speaker Separation / Diarization ("You" vs. "Caller")**
   - *Where:* `WhisperOutputParser.kt`, `LocalAiEngine.kt`, `RecordingStore.kt` (`TranscriptSegment`), `RecordingsScreen.kt`.
   - *How:*
     - `WhisperBridge.transcribeWavSegments(..., diarize = true)` already exposes `speaker_turn_next` for tinydiarize (`*-tdrz`) Whisper models!
     - If a recording is stereo (left = mic, right = remote), `AudioWavDecoder` can detect channel energy per segment for free speaker attribution without extra models.
     - Render transcripts in `RecordingsScreen` as alternating chat-style bubbles ("Speaker 1" / "Speaker 2" or "You" / caller name).

2. **"Ask My Calls" (Local RAG Q&A across call history)**
   - *Where:* `SmartSearchEngine.kt`, `LocalAiEngine.kt`, `CallProcessingCoordinator.kt`, `RecordingsScreen.kt`.
   - *How:* Take the top 5–8 `SearchHit` chunks from `SmartSearchEngine`, feed them as `contextBlock` into `LlamaBridge.generateWithContext(...)` with an explicit citation prompt (`[Call #id @ MM:SS]`), and display a synthesized natural-language answer above the search results with clickable timestamp links (e.g., *"What did the plumber quote me last week?"*).

3. **Structured Action Item & Entity Extraction**
   - *Where:* `SummaryParser.kt`, `RecordingStore.kt`, `RecordingsScreen.kt`.
   - *How:* Extend the LLM prompt (or use `LlamaBridge.generateJsonWithContext`) to extract structured dates/appointments, phone numbers, addresses, prices, and follow-up tasks. Render 1-tap action chips in `AiNotesCard`: **Add to Calendar** (`Intent.ACTION_INSERT` on `CalendarContract.Events`), **Copy number/address**, or **Open in Maps** (`geo:` intent).

4. **Auto-Tagging, Smart Categories & Favorites**
   - *Where:* `RecordingStore.kt` (`tags`, `starred`), `SummaryParser.kt`, `RecordingsScreen.kt`.
   - *How:* Have the local LLM assign 1–3 concise tags (`Work`, `Medical`, `Finance`, `Delivery`, `Family`, `Important`), allow manual editing/starring, and add horizontally scrollable filter chips at the top of `RecordingsScreen`.

5. **Contact History Timeline & Pre-Call "Catch-Up" Brief**
   - *Where:* New `ContactDetailScreen.kt` + `MainActivity.kt`.
   - *How:* Tapping a contact's avatar/name opens all calls with that person in chronological order, plus an on-demand local LLM "Catch-Up Brief" merging the summaries of the last 3–5 calls before calling them back.

### Quality-of-Life & Privacy Enhancements
6. **Upgraded Audio Player (`PlayerController.kt` + `RecordingsScreen.kt`)**
   - Add `±10s` skip buttons, a lightweight amplitude waveform bar computed while decoding/probing, and optional silence skipping.

7. **Markdown Export & "Keep Notes, Purge Audio"**
   - Export call metadata + summary + key points + timestamped transcript to `.md` via `CreateDocument("text/markdown")` (great for Obsidian / Logseq / Nextcloud Notes).
   - Add an option so when an audio file is deleted from `Recordings/CallRecordings` to save phone storage, `RecordingStore.syncDiscovered` can archive the text notes/summary/transcript instead of deleting the DB row.

8. **Encrypted Local Database (Optional)**
   - Wrap `call_notes.db` with SQLCipher + Android Keystore-backed key if the user wants transcripts/summaries encrypted independently of OS FBE.

9. **Optional VoIP-Only Recording Mode (Only If Requested Later)**
   - GrapheneOS's native Dialer covers cellular calls only; if the user later wants WhatsApp/Signal/Telegram recording, the removed Shizuku/accessibility capture path can be referenced from git history (`upstream/main`) behind an opt-in build flavor so the default GrapheneOS APK stays completely permission-minimal.
