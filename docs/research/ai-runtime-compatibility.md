# On-Device AI Runtime Compatibility & Hardware Benchmark Study

> **Date:** December 2026  
> **Scope:** Empirical compatibility, security-hardening, memory, and performance evaluation of on-device AI runtimes for **Recall** across **GrapheneOS** (primary target) and **PixelOS / stock-like Android** (compatibility target).  
> **Privacy:** All tests used synthetic/public-domain audio (`jfk.wav`, sample OGG) and synthetic call transcripts inside isolated temporary probe APKs; no personal recordings or PII were accessed.

---

## 1. Executive Summary & Recommended Stack

Real-device testing across three Pixel generations (**Pixel 6**, **Pixel 9 Pro XL**, and **Pixel 10 Pro XL**) proved four decisive conclusions:

1. **Do not use Google AICore / ML Kit GenAI.**
   - Fails on GrapheneOS even with Sandboxed Google Play + production `com.google.android.aicore` installed (`ErrorCode 606 FEATURE_NOT_FOUND` — AICore cannot fetch remote manifest configs without Private Compute Services and privileged system permissions).
   - Unavailable on older Pixels (Pixel 6 ships only a stub package).
   - Silently injects `android.permission.INTERNET` and `ACCESS_NETWORK_STATE` via Gradle manifest merger.
   - Cannot run custom models, long-form timestamped STT, or vector embeddings.

2. **Real hardware Tensor G5 NPU acceleration *works* on 100% de-Googled GrapheneOS — with zero Play Services and zero `INTERNET` permission.**
   - Using Google’s open-source **LiteRT-LM** (`com.google.ai.edge.litertlm:litertlm-android:0.20.1`) + `litert-npu-runtime-google-tensor:2.4.1`, an AOT-compiled **Gemma 4 E2B** model ran directly on Pixel 10 Pro XL’s **Tensor G5 EdgeTPU (`EdgetpuTachyonCore`)** at **`21.4 tok/s`** (`2.1 s` init, only **323 MB** app PSS, cleanly releasing back to **102 MB PSS / 3 MB native heap**).
   - Requires `packaging.jniLibs.useLegacyPackaging = true` (so `libLiteRtDispatch_GoogleTensor.so` is extracted to `nativeLibraryDir`) and `<uses-native-library android:required="false" />` declarations for vendor EdgeTPU/OpenCL libraries.

3. **`sherpa-onnx` + NVIDIA Parakeet TDT 0.6B INT8 is dramatically faster than `whisper.cpp` on every tested Pixel.**
   - On Pixel 10 Pro XL (GrapheneOS 17): **`0.052x` RTF (~19.3× faster than real-time)** — a 10-minute call transcribes in ~31 seconds with punctuation, capitalization, and word timestamps.
   - On Pixel 9 Pro XL (GrapheneOS 17, full hardware MTE): **`0.126x` RTF (~8× real-time)** — **4× faster** than Llamatik’s `whisper.cpp` `base.en` (`0.47–0.50x` RTF).
   - Even for the exact same **Whisper `base.en`** architecture, `sherpa-onnx` INT8 was **2.5× faster** than Llamatik `whisper.cpp` on Pixel 9 Pro XL (`0.192x` vs `0.47x` RTF).
   - **4 threads** consistently outperformed 6 threads on Tensor G4 and G5 because pinning to 4 threads avoids spilling onto slow efficiency cores.

4. **Best-of-breed pluggable runtime architecture for Recall (100% offline, zero `INTERNET`, GrapheneOS + PixelOS):**
   - **Speech-to-Text (`TranscriptionEngine`):** **`sherpa-onnx`** (`arm64-v8a`, ~39 MB APK overhead) supporting **Parakeet TDT 0.6B INT8** (English/multilingual v3, fastest & highest quality) and **Whisper INT8** (broad multilingual fallback), pinned to `4` threads by default.
   - **LLM Summarization (`SummarizationEngine`):** Pluggable dual-backend behind a single `Mutex`:
     - **Universal GGUF CPU backend (`llama.cpp` / Llamatik):** Fast cold load (`1.8–4.0 s`), low & predictable RAM (`~2.0 GB PSS` for 1.5B Q4_K_M, releases cleanly to `<10 MB` native heap), works identically on **Pixel 6 → Pixel 10+** and non-Pixel devices with any GGUF model.
     - **Optional LiteRT-LM accelerator backend:**
       - **Tensor G5+ NPU (`Backend.NPU`)** *only* when the SoC matches an AOT-compiled `.litertlm` model (e.g., `ro.soc.model == "Tensor G5"` + `*_Google_Tensor_G5.litertlm`) — delivers **~21 tok/s** on Gemma 4 E2B with **323 MB** app PSS.
       - **OpenCL GPU (`Backend.GPU`)** as an opt-in speed boost on supported devices (`~10.6–11.3 tok/s` on Pixel 9/10, `~8.2 tok/s` on Pixel 6), with explicit awareness of first-run shader compile (`46–99 s`, cached to `6 s` afterward) and driver PSS retention (`0.8–2.4 GB` until process exit).
   - **Semantic Search Embeddings (`EmbeddingEngine`):** **`llama.cpp` (`nomic-embed-text-v1.5` Q4_K_M)** — loads in `254–373 ms`, embeds 3 passages in `195–253 ms`, peaks at `226–257 MB PSS`, and releases cleanly back to `<10 MB` native heap.

---

## 2. Test Hardware & OS Matrix

All three devices ran **unrooted** with **GrapheneOS Exploit Protection Compatibility Mode OFF** (full MTE + Hardened Malloc where supported).

| Device | OS / API | SoC & CPU Topology | GPU | RAM | Google / AICore State |
|---|---|---|---|---|---|
| **Pixel 6** (`oriole`) | PixelOS Android 16 (API 36) | Tensor G1 (`ARMv8.2`, `asimddp`, no `i8mm`, no MTE)<br>`4×1.80 + 2×2.25 + 2×2.80 GHz` | ARM Mali-G78 (`/dev/mali0`, OpenCL + Vulkan 1.4) | 7.8 GB | Full GMS + `com.google.android.as.oss` + `com.google.android.aicore` **stub** (`0.stub...`) |
| **Pixel 9 Pro XL** (`komodo`) | GrapheneOS Android 17 (API 37, `2026111801`) | Tensor G4 (`ARMv9.2`, `i8mm`, `bf16`, `sve2`, **`mte`/`mte3`**)<br>`4×1.95 + 3×2.60 + 1×3.11 GHz` | ARM Mali-G715 (`/dev/mali0`, OpenCL + Vulkan 1.4) | 15.5 GB | Sandboxed Google Play + production `com.google.android.aicore` (`0.release.prod_aicore_20260402...`), no `com.google.android.as.oss` |
| **Pixel 10 Pro XL** (`mustang`) | GrapheneOS Android 17 (API 37, `2026111800`) | Tensor G5 (`ARMv9`, `arm64-v8a` only)<br>`2×2.25 + 5×3.05 + 1×3.78 GHz` | Imagination PowerVR (`/dev/pvr_sync`, OpenCL + Vulkan) | 15.2 GB | **100% de-Googled** (no GMS, no Play Store, no AICore) |

---

## 3. GrapheneOS Security Hardening & Accelerator Audit

### Memory Tagging Extension (MTE) & Hardened Malloc
- Logcat on Pixel 9 Pro XL confirmed GrapheneOS actively enforced hardware MTE on every probe process:
  ```text
  D Zygote : FORCIBLY_ENABLE_MEMORY_TAGGING is set, enabling M_BIONIC_BLOCK_HEAP_TAGGING_LEVEL_DOWNGRADE and M_BIONIC_ENABLE_SIGCHAINLIB_MTE_SIGSEGV_INTERCEPTION
  ```
- **Zero MTE faults, zero Hardened Malloc aborts, and zero W^X / dynamic-code-loading violations** occurred across all three tested native runtimes (`Llamatik`, `sherpa-onnx`, and `LiteRT-LM`) with Exploit Protection Compatibility Mode **OFF**.

### Vendor GPU & EdgeTPU Access on De-Googled GrapheneOS
Even on the **100% de-Googled Pixel 10 Pro XL**, GrapheneOS preserves vendor public libraries and HAL services required for local hardware acceleration:

- **Public vendor libraries (`/vendor/etc/public.libraries.txt`):**
  - Pixel 6: `libOpenCL.so`, `libOpenCL-pixel.so`, `libedgetpu_client.google.so`, `libedgetpu_util.so`
  - Pixel 9 Pro XL & Pixel 10 Pro XL: adds `libedgetpu_litert.so`, `libedgetpu_tachyon.google.so`, `lib_aion_buffer.so`, `libgxp.so`
- **Running HAL services:**
  - All 3 Pixels: `android.hardware.neuralnetworks.IDevice/google-edgetpu`, `com.google.edgetpu.IEdgeTpuAppService/default`
  - Pixel 10 Pro XL (Tensor G5): additionally runs **`com.google.edgetpu.tachyon.IComputeService/default`** (`EdgetpuTachyonCore`), which handled AOT LiteRT NPU execution directly from an unprivileged app sandbox.
- **Direct GPU nodes:** `/dev/mali0` (Pixel 6/9) and `/dev/pvr_sync` + `/dev/dri/renderD128` (Pixel 10) are `crw-rw-rw-` (`u:object_r:gpu_device:s0`), allowing OpenCL compute without elevated privileges.

---

## 4. Investigation 1: Google AICore & ML Kit GenAI

Tested with `com.google.mlkit:genai-summarization:1.0.0-beta1` and `com.google.mlkit:genai-prompt:1.0.0-beta5`.

| Check | Pixel 6 (PixelOS 16) | Pixel 9 Pro XL (GrapheneOS 17 + Sandboxed Play) |
|---|---|---|
| `com.google.android.aicore` state | System stub (`0.stub.aicore...`) | User-installed production APK (`0.release.prod_aicore...`), unprivileged, no `INTERNET` |
| `genai-summarization` `checkFeatureStatus()` | `UNAVAILABLE (0)` (1 ms) | **`GenAiException [ErrorCode 606]`**: `3-PREPARATION_ERROR / 606-FEATURE_NOT_FOUND: Feature 621 is not available.` |
| `genai-prompt` `checkStatus()` | `UNAVAILABLE (0)` (1 ms) | **`GenAiException [ErrorCode 606]`**: `3-PREPARATION_ERROR / 606-FEATURE_NOT_FOUND: Feature 636 is not available.` → `UNAVAILABLE (0)` |
| Root cause in logcat | Hardware unsupported (Tensor G1) | Binding via `GmcLib` succeeded, but AICore logged `ftk: Failed to fetch manifest config from source for com.google.android.aicore` (missing Private Compute Services `com.google.android.as.oss` and privileged system permissions `USE_ON_DEVICE_INTELLIGENCE`, `READ_DEVICE_CONFIG`, `MANAGE_VIRTUAL_MACHINE`). |
| Merged APK permissions | **Silently injected `android.permission.INTERNET`**, `ACCESS_NETWORK_STATE`, `com.google.android.apps.aicore.service.BIND_SERVICE` | Same — violates Recall's zero-`INTERNET` invariant. |

**Conclusion:** AICore cannot serve as a general or GrapheneOS-compatible backend, nor can it run custom models, Whisper/Parakeet STT, or vector embeddings.

---

## 5. Investigation 2: Speech-to-Text (STT) Benchmarks

Test input: 11.00-second 16 kHz mono English speech clip (`jfk.wav`), plus `AudioWavDecoder` decoding of OGG audio.

| Runtime & Model | Threads | Pixel 6 (PixelOS 16) | Pixel 9 Pro XL (GrapheneOS 17, MTE) | Pixel 10 Pro XL (GrapheneOS 17, De-Googled) | Peak PSS → Released Native Heap |
|---|---|---|---|---|---|
| **Llamatik `whisper.cpp`** `tiny.en-q5_1` (31 MB) | default (fixed) | 1.63 s (`0.148x` RTF) | 3.22 s (`0.292x` RTF) | *(not needed)* | 148–176 MB → 3–7 MB |
| **Llamatik `whisper.cpp`** `base.en-q5_1` (57 MB) | default (fixed) | 3.67 s (`0.334x` RTF) | 5.18–5.55 s (`0.47–0.50x` RTF) | *(not needed)* | 201–226 MB → 3–7 MB |
| **`sherpa-onnx` v2.0.3** Whisper `base.en` INT8 (153 MB) | **4** | 3.29 s (`0.299x` RTF) | **2.12 s (`0.192x` RTF)** | **1.12 s (`0.102x` RTF)** | 509–544 MB → 8–12 MB |
| **`sherpa-onnx` v2.0.3** Whisper `base.en` INT8 (153 MB) | 6 | **2.86 s (`0.260x` RTF)** | 2.38–3.02 s (`0.217–0.274x`) | 1.48–1.69 s (`0.135–0.153x`) | 506–542 MB → 8–12 MB |
| **`sherpa-onnx` v2.0.3** **Parakeet TDT 0.6B v2 INT8** (631 MB) | **4** | 2.39 s (`0.217x` RTF) | **1.38 s (`0.126x` RTF)** | **0.57 s (`0.052x` RTF — 19.3× RT!)** | 900–937 MB → 8–12 MB |
| **`sherpa-onnx` v2.0.3** **Parakeet TDT 0.6B v2 INT8** (631 MB) | 6 | **1.99 s (`0.181x` RTF)** | 1.41–1.54 s (`0.129–0.140x`) | 1.05–1.07 s (`0.095–0.098x`) | 902–938 MB → 8–12 MB |

### Key STT Observations
- **Parakeet TDT 0.6B v2 INT8** produced clean punctuation, capitalization, and **33 token-level timestamps** on the 11-second sample, while running **4× faster** than Llamatik `whisper.cpp` `base.en` on Pixel 9 Pro XL and **19.3× real-time** on Pixel 10 Pro XL.
- **Why 4 threads beat 6 threads on Tensor G4 & G5:** Pinning `numThreads = 4` keeps ONNX Runtime on the big/mid performance cores (`1×X4 + 3×A720` on G4; `1×X4 + 5×A725` on G5) instead of synchronizing across slower efficiency cores.
- **APK & permission footprint (`arm64-v8a`):** `sherpa-onnx-2.0.3.aar` adds ~39 MB APK size and **zero permissions** (zero `INTERNET`).
- **Llamatik `whisper.cpp` quirk:** `WhisperBridge` does not expose `numThreads` (and `libparakeet.so` inside `com.llamatik:core-android:2.5.2` is not exposed to Kotlin). Under Pixel 9 Pro XL's enforced hardware MTE, Llamatik's Whisper ran 1.5–2× slower than on Pixel 6 even across 3 warm runs while plugged in with Battery Saver OFF.

---

## 6. Investigation 3: LLM Summarization & Embeddings Benchmarks

All LLM benchmarks summarized the same 8-turn lease-renewal call transcript (`maxTokens = 256` / `maxNumTokens = 2048`).

### 6.1 `Qwen2.5-1.5B-Instruct` — Apples-to-Apples Across Runtimes & Accelerators

| Runtime & Backend | Quant / Size | Pixel 6 (Tensor G1, Mali-G78) | Pixel 9 Pro XL (Tensor G4, Mali-G715) | Pixel 10 Pro XL (Tensor G5, PowerVR) | Peak PSS → Released PSS |
|---|---|---|---|---|---|
| **Llamatik `llama.cpp` CPU** (6 thr) | Q4_K_M (1.1 GB) | init `4.0 s` · gen `22.5 s` · **`5.8 tok/s`** | init `1.8 s` · gen `17.7 s` · **`7.9 tok/s`** | *(expected ~11–13 tok/s)* | **2.00–2.04 GB → 72–105 MB** (nativeHeap `6–9 MB`) |
| **Llamatik `llama.cpp` CPU** (4 thr) | Q4_K_M (1.1 GB) | init `5.1 s` · gen `22.4 s` · `5.1 tok/s` | init `2.2 s` · gen `15.4 s` · `7.4 tok/s` | — | 2.00–2.04 GB → 72–104 MB |
| **LiteRT-LM `0.20.1` CPU** (XNNPACK) | Q8 (1.5 GB) | init `17.2 s` · gen `19.3 s` · `4.5 tok/s` | init `10.2 s` · gen `18.1 s` · `4.8 tok/s` | init `1.1–3.2 s` · gen `10.8–11.1 s` · **`8.1 tok/s`** | 1.98–2.03 GB → 117–161 MB |
| **LiteRT-LM `0.20.1` GPU** (OpenCL) | Q8 (1.5 GB) | init `99.1 s` cold · gen `6.1 s` · **`8.2 tok/s`** | init `74.0 s` cold · gen `11.5 s` · **`10.6 tok/s`** | init `46.5 s` cold / **`6.1 s` warm** · gen `11.0–11.7 s` · **`10.7–11.3 tok/s`** | **2.58–3.86 GB → 0.81–2.43 GB retained by GPU driver!** |
| **LiteRT-LM `0.20.1` NPU** *(uncompiled model)* | Q8 (1.5 GB) | **OOM killed by LMK** (`3.66 GB RSS + 2.35 GB swap`) | init `18.5 s` · gen `39.0 s` (CPU fallback, `2.2 tok/s`) | *(skipped; wrong model)* | **8.33 GB peak** on Pixel 9 Pro XL — **DO NOT USE uncompiled NPU!** |

### 6.2 Real Tensor G5 NPU Benchmark — AOT-Compiled `Gemma 4 E2B` on De-Googled GrapheneOS

Model: `litert-community/gemma-4-E2B-it-litert-lm` → `gemma-4-E2B-it_Google_Tensor_G5.litertlm` (3.0 GB, ungated, AOT-compiled for Google Tensor G5).

| Run (Pixel 10 Pro XL, GrapheneOS 17, De-Googled) | Init Time | Generation Time (699 chars) | Throughput | App PSS (Loaded / Peak / Released) | Hardware Proof |
|---|---|---|---|---|---|
| **Run #1** (`Backend.NPU`) | `3.19 s` | `9.31 s` | **`18.8 tok/s`** | `178 MB` / **`323 MB`** / **`104 MB`** (`nativeHeap 4 MB`) | `EdgetpuTachyonCore` virtual device + `S7M_VDD_TPU: 150.68 mW` |
| **Run #2** (`Backend.NPU`) | **`2.12 s`** | **`8.15 s`** | **`21.4 tok/s`** | `183 MB` / **`323 MB`** / **`102 MB`** (`nativeHeap 3 MB`) | `[VD 2].state DESTROYED` clean release |

### 6.3 Smaller Models & Vector Embeddings

- **`Qwen2.5-0.5B-Instruct` Q4_K_M (`Llamatik` CPU, 6 thr):** `9.5 tok/s` (`680 MB PSS`) on Pixel 6; `12.3 tok/s` (`711 MB PSS`) on Pixel 9 Pro XL — fast and light, but noticeably weaker summarization accuracy and formatting than `1.5B`.
- **`Qwen3-0.6B.litertlm` (`LiteRT-LM`):** Generates long internal `<think>` chains by default (`91–106 s` CPU, `34–35 s` GPU; `2.29–2.35 GB PSS` on GPU). Not recommended unless thinking mode is disabled in the prompt template.
- **Embeddings (`nomic-embed-text-v1.5.Q4_K_M.gguf`, 81 MB, `Llamatik` CPU):**
  - Pixel 6: init `373 ms`, 3 embeddings in `253 ms`, `dim = 768`, cosine similarity `0.826` (match) vs `0.559` (unrelated), `226 MB PSS → 72 MB PSS`.
  - Pixel 9 Pro XL: init `254 ms`, 3 embeddings in `195 ms`, `dim = 768`, cosine similarity `0.831` (match) vs `0.553` (unrelated), `257 MB PSS → 101 MB PSS`.
- **Sequential lifecycle stress test (`Llamatik`):** Whisper → release → Qwen 0.5B → shutdown → Qwen 1.5B → shutdown → Nomic Embed → shutdown → Whisper re-init **passed with zero leaks** on both Pixel 6 (`nativeHeap 9 MB`) and Pixel 9 Pro XL (`nativeHeap 6 MB`).

---

## 7. Critical Gotchas & Bugs Caught on Real Devices

1. **LiteRT NPU requires extracted native libraries (`useLegacyPackaging = true`):**
   - Android defaults to `extractNativeLibs = false` (`useLegacyPackaging = false`), leaving `libLiteRtDispatch_GoogleTensor.so` inside the APK. `Backend.NPU(context.applicationInfo.nativeLibraryDir)` then fails immediately with `Dispatch library not found`.
   - **Fix:** Set `packaging { jniLibs { useLegacyPackaging = true } }` in `app/build.gradle.kts` **and** declare `<uses-native-library android:required="false" />` for `libOpenCL.so`, `libOpenCL-pixel.so`, `libedgetpu_litert.so`, `libedgetpu_tachyon.google.so`, `libedgetpu_client.google.so`, `libedgetpu_util.so`, `lib_aion_buffer.so`, and `libgxp.so`.

2. **Never invoke `Backend.NPU` on a non-AOT-compiled model or mismatched SoC:**
   - Passing a generic `.litertlm` model to `Backend.NPU` triggers LiteRT's on-device compiler plugin fallback, spiking RAM to **6–8+ GB** (causing immediate LMK OOM kills on 8 GB phones like Pixel 6) and still falling back to slow CPU execution (`0.6–2.2 tok/s`).
   - **Rule:** Gate `Backend.NPU` strictly on matching SoC (`Build.SOC_MODEL` / `ro.soc.model`) **and** verified AOT model metadata/filename (e.g., `Google_Tensor_G5`).

3. **OpenCL GPU driver memory retention & cold shader compile:**
   - Mali (Pixel 6/9) and PowerVR (Pixel 10) OpenCL drivers keep **0.8–2.4 GB PSS** allocated even after `Engine.close()` until the process exits, and first-run shader compilation takes **46–99 s** (cached to ~`6 s` in `cacheDir` on subsequent loads).
   - **Rule:** If offering `Backend.GPU`, persist `cacheDir` cleanly across runs, show a one-time "Optimizing model for GPU…" notice on first load, and either keep GPU inference optional or isolate it in a dedicated `:ai` worker process so closing the worker reclaims driver memory immediately.

4. **LiteRT-LM manifest permissions:**
   - `litertlm-android:0.20.1` + `litert-npu-runtime-google-tensor:2.4.1` merged **zero `INTERNET` permission** (it only brought in standard `WorkManager` permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `ACCESS_NETWORK_STATE`).

5. **Real parsing bug caught in PR #3's `SummaryParser.kt`:**
   - Smaller instruction models (`Qwen2.5-0.5B`, `Gemma 4`, `Qwen3`) wrap headers in Markdown bold like `**SUMMARY:**` or `**Key Points:**`. `SummaryParser` matched leading `*` as a bullet character before checking for headers, yielding broken output like `SUMMARY: *SUMMARY:**`.
   - **Fix:** Strip surrounding Markdown emphasis (`**`, `__`, `#`) from each line before checking `summary:` / `key_points:` prefixes.

---

## 8. Recommended Integration Plan for Recall

1. **Split `AiEngine` into capability-specific pluggable interfaces** behind one shared single-model-in-RAM `Mutex`:
   - `TranscriptionEngine` — primary implementation: **`SherpaOnnxTranscriptionEngine`** (Parakeet TDT 0.6B INT8 + Whisper INT8, default `4` threads); optional `WhisperCppTranscriptionEngine` fallback for users who already imported `.bin` GGML models.
   - `SummarizationEngine` — primary universal implementation: **`LlamaCppSummarizationEngine`** (GGUF Q4_K_M, `1.5B–3B`); optional **`LiteRtLmSummarizationEngine`** unlocking **Tensor G5+ NPU** (`21+ tok/s`, `323 MB` app PSS) and opt-in **OpenCL GPU**.
   - `EmbeddingEngine` — **`LlamaCppEmbeddingEngine`** (`nomic-embed-text-v1.5` Q4_K_M, 81 MB, ~200 ms).
2. **Keep APK size lean for GrapheneOS:** Filter ABIs to `arm64-v8a` for release builds (or ABI splits).
3. **Run processing in `WorkManager` (foreground dataSync worker):** Long calls survive app backgrounding, respect optional charging/battery constraints, and (optionally in a `:ai` process) guarantee 100% GPU/native memory reclamation when the queue empties.
4. **Rebase PR #3 (`feat/local-ai-smart-search`) onto `main`** (preserving PR #6's metadata sheet and PR #7's UI/UX refresh & starring), apply the `SummaryParser` Markdown-bold fix, and wire the new `sherpa-onnx` + optional `LiteRT-LM` backends cleanly.
