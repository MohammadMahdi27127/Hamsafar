# Voice Companion — sherpa-onnx Keyword Spotting (KWS)

This document describes the offline wake-word implementation used by Hamsafar
Voice Companion after removing the Picovoice Porcupine integration.

## Overview

- **Engine:** sherpa-onnx Keyword Spotting (`KeywordSpotter`, official Kotlin API).
- **Runtime:** pinned `sherpa-onnx-1.13.8.aar` from
  `https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-1.13.8.aar`
  (SHA-256 `633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96`).
- **No account, AccessKey, subscription, cloud call, or network download** is
  required at runtime. Model files are packaged offline in the APK.
- **English wake phrase only** in this task. Default phrase: `Computer`.

## Model

Selected model: `sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01`
(English, Zipformer transducer, BPE modeling unit, trained on GigaSpeech XL).

Official release archive:
`https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2`

Archive SHA-256:
`f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a`

The official INT8 variant from the documentation is used:

| Packaged asset (`kws/…`) | Size | SHA-256 |
|---|---:|---|
| `encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 4,807,159 | `1e721676515bcd42a186979733981213c66c80db680e1cc582dfedf3be76e678` |
| `decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 277,985 | `e40ff43297abe815e8898494c17e71bba2152d9d40fa3eb803f75d0f7533329a` |
| `joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx` | 163,380 | `eae9da0c7e1e6c6a3f4cc42d167899c388f6c6701b94cb96320e4f55df79624c` |
| `tokens.txt` | 5,006 | `fd2ded4050a55d2b1578870ba8697d02371980217806b7558bd0a5cc60f3ba53` |

The tokenizer `bpe.model` (SHA-256
`c8a2a0129c4ab8e463164c142f82d25649661b122c8cd0b7aab5c9e80b90ad24`) is
fetched to `.voice-assets/kws-tools/bpe.model` and used **only offline** to
generate keyword tokens. It is not packaged into the APK.

Model parameters used by the engine (`KwsModelSpec`):

- `sampleRate = 16000`
- `featureDim = 80`
- `modelType = "zipformer2"`
- `numThreads = 1`
- `provider = "cpu"`
- `maxActivePaths = 4`
- `keywordsScore = 1.0`
- `keywordsThreshold = 0.25`
- `numTrailingBlanks = 1`

The official `…-mobile.tar.bz2` variant was also evaluated, but its encoder
failed with an ONNX Runtime `Reshape` shape mismatch against the available
test runtime. The official full package's INT8 files were verified with real
inference and are used instead; their total size is about 5.2 MB.

### Model licensing

- sherpa-onnx source code: Apache License 2.0.
- The model package `README.md` metadata states
  `license: Apache License 2.0`.
- GigaSpeech dataset repository (`SpeechColab/GigaSpeech`) ships an Apache
  License 2.0 `LICENSE`.
- The model archive itself does **not** contain a separate model-specific
  `LICENSE` or `NOTICE` file; the Apache-2.0 metadata in the model card is the
  only model-level license statement. Redistribution/commercial use therefore
  appears permitted under Apache-2.0, but a legal review and retention of the
  upstream model card/attribution is recommended before a production release.
- No paid SDK, AccessKey, or cloud API is introduced.

## Keyword configuration and tokenization

The tracked catalog is
`android/app/src/main/assets/kws/keywords_catalog.txt`. Each non-comment line
is:

```text
<English phrase>|<pre-tokenized sherpa-onnx keyword line>
```

Default entry:

```text
Computer|▁COMP U TER :1.0 #0.25
```

Tokens were generated with the official tooling from the pinned model:

```bash
sherpa-onnx-cli text2token \
  --tokens tokens.txt \
  --tokens-type bpe \
  --bpe-model bpe.model \
  --text keywords_raw.txt \
  --output keywords.txt
```

`COMPUTER` encodes to `▁COMP U TER`. The engine validates every token against
the installed `tokens.txt` before native initialization and writes the selected
line to a per-install `keywords_active.txt` file passed to
`KeywordSpotterConfig.keywordsFile`.

To add or tune a phrase, edit the catalog asset (no application logic change):
add a line using official BPE tokens and optionally `:<boosting-score>` /
`#<trigger-threshold>`. The initial values (`1.0` / `0.25` / trailing blanks
`1`) follow the official int8 example for this model.

## Audio architecture — one microphone owner

- The only `AudioRecord` instances are inside `TyniAsrEngine`
  (`:feature:chat/.../SpeechEngines.kt`), guarded by the process-wide
  `running` single-session lock.
- The KWS engine implements `WakeWordEngine` and consumes PCM through
  `SharedTyniAsrEngine.pcmCapture(context)` →
  `PcmCaptureOwner.startCaptureSession(PcmCaptureCallbacks)`.
- The engine never constructs `AudioRecord`, never calls `startRecording`, and
  never uses a second capture pipeline.
- Shared capture format: 16 kHz, mono, `FloatArray` in `[-1, 1]` (PCM 16-bit
  converted to float).
- The engine chunks PCM into 100 ms frames (1,600 samples) and feeds
  `OnlineStream.acceptWaveform(samples, 16000)` in order.
- Inference runs on a dedicated `hamsafar-kws` worker thread. The capture
  callback only copies samples into a bounded `ArrayBlockingQueue`
  (`queueCapacity = 8`, about 1.6 s of audio); if full, the oldest queued chunk
  is dropped and a diagnostic counter/log is updated. The microphone thread is
  never blocked by model inference.
- Cancellation calls only the engine's own `PcmCaptureSession.cancel()`; idle
  `stop()` never cancels another surface's session.

## Lifecycle and diagnostics

`SherpaOnnxWakeWordEngine` exposes:

- `readiness: StateFlow<VoiceRuntimeReadiness>` — `NotConfigured`,
  `AssetMissing`, `NativeLibraryUnavailable`, `ModelLoadFailed`,
  `KeywordConfigInvalid`, `InitializationFailed`, `RuntimeError`, `Ready`.
- `engineState: StateFlow<WakeEngineState>` — `NOT_READY`, `READY`, `STARTING`,
  `ARMED`, `DETECTED`, `FAILED`.
- `diagnostics()` — inference frame count, last inference duration, dropped
  chunks, detection count, last detected keyword, last error.

`ensureReady()` performs a real probe: loads `sherpa-onnx-jni`, installs the
model assets into app-private storage, validates the catalog against
`tokens.txt`, constructs a real `KeywordSpotter`, creates and releases a real
stream. Asset presence alone is never reported as `Ready`.

`start()` claims a single active session generation, writes the selected
keyword line, creates a fresh detector/stream, starts the bounded worker, then
starts the shared PCM session and waits for `onListening` before returning
success. The controller moves to `ARMED` only after this succeeds. `stop()`,
failures, and detection clean up the session, cancel the capture session,
shut down the worker, and release native stream/detector resources. Generation
IDs fence stale capture/worker callbacks.

Duplicate suppression: the KWS stream is reset after every detection; the
session lock prevents multiple active engines; a configurable cooldown
(`DEFAULT_COOLDOWN_MS = 1000 ms`) suppresses repeated acoustic detections of
the same phrase across rapid re-arms without permanently blocking future wake
events. While the controller is processing or speaking, the wake engine is not
running, so no second session can start.

## Wake pipeline

```text
VoiceCompanionService (foreground, audio focus)
  → SharedTyniAsrEngine.pcmCapture() (single AudioRecord owner)
  → PcmCaptureSession → SherpaOnnxWakeWordEngine
  → sherpa-onnx KeywordSpotter detects English phrase
  → controller: WAKE_CANDIDATE → SPEAKER_VERIFY
  → existing Sherpa speaker embedding verification (fail-closed)
  → SESSION_STARTING → existing Tyni Persian ASR
  → existing Central Agent gateway (permissions/confirmations unchanged)
  → existing Persian TTS pipeline
```

Speaker verification remains unchanged and fail-closed: `ModelUnavailable` and
`ProfileNotEnrolled` both map to `REJECT_AND_REARM`; the Central Agent is not
called unless verification proceeds. The KWS model is not used for speaker
verification.

## Build, assets, and tests

Fetch the pinned, SHA-256 verified assets (KWS model files are `full` scope):

```bash
scripts/voice-assets/fetch-voice-assets.sh --scope full
# Windows:
powershell -ExecutionPolicy Bypass -File scripts/voice-assets/fetch-voice-assets.ps1 -Scope full
```

Build and test:

```bash
cd android
./gradlew :core:common:testDebugUnitTest \
  :feature:voice-companion:compileDebugKotlin \
  :feature:voice-companion:testDebugUnitTest \
  :feature:voice-companion:assembleDebug \
  :app:compileDebugKotlin \
  :app:testDebugUnitTest \
  :app:assembleDebug
```

Instrumentation (real model inference on an attached device/emulator):

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=app.hamsafar.android.SherpaOnnxKwsAndroidTest
```

The AAR packages native libraries for `arm64-v8a`, `armeabi-v7a`, `x86`, and
`x86_64`; `minSdk` is 28. The target device `Xiaomi Redmi Note 8 Pro`
(Android 11) uses `arm64-v8a`.

## Known limitations

- Only phrases present in `keywords_catalog.txt` are accepted; arbitrary
  runtime text is not BPE-tokenized on-device. Currently only `Computer` is
  configured.
- Persian wake words are not implemented.
- Open-vocabulary KWS can trigger on acoustically similar words (for example,
  the generated TTS sample "Computers" triggered `COMPUTER`). Tune
  score/threshold in the catalog for a production noise profile.
- Device validation on Redmi Note 8 Pro and battery/CPU measurements on that
  device are still pending; emulator and Python inference results are recorded
  in the final delivery report.
