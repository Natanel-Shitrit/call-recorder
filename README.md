# Call Recorder

[![CI](https://github.com/joroizin/call-recorder/actions/workflows/ci.yml/badge.svg)](https://github.com/joroizin/call-recorder/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

An Android app that records phone calls automatically, without root. Recordings stay in the
app's private storage and the app has **no internet permission**, so nothing can leave the phone
unless you share it yourself.

- No root needed; targets Android 12 and later
- Starts when a call connects and stops when it ends
- Labels each recording with the number, contact name and call direction
- Built-in player, search, share and "save a copy"
- Optional recording of internet calls (WhatsApp, Signal, Telegram and similar)
- Automatic volume levelling so the quieter side of the call is audible
- Old recordings are deleted automatically after 90 days (configurable, from 1 day to forever)
- No ads, no analytics, no network access, no third-party SDKs

> [!IMPORTANT]
> **Recording calls is regulated, and the rules differ by country and state.** Many places
> require the consent of everyone on the call. This app does not play a notice or ask for
> consent on your behalf. You are responsible for knowing and following the law where you and
> the other party are. Nothing in this repository is legal advice.

> [!WARNING]
> **This project was vibe-coded.** All of the code was written by an AI coding assistant, and I
> have never read or reviewed it myself. It works on my phone, but treat it as unaudited
> software: read the source before you trust it with anything that matters to you.

## Status

This is a personal project that I maintain in my spare time. It was developed and tested on a
Pixel 10 Pro. It relies on behaviour of the Android audio policy that is in AOSP but
that device makers can change, so it may not work on every phone. Reports from other devices,
working or not, are very welcome: see [Contributing](#contributing).

The app is not on Google Play and cannot be: Play policy does not allow the accessibility API to
be used for call recording. [Download the APK](#download) from the Releases page or
[build it from source](#build).

## How it works

Since Android 10, the system silences microphone capture for every ordinary app while a call is
active. Capturing the real call audio (`VOICE_CALL` / `VOICE_DOWNLINK`) needs
`CAPTURE_AUDIO_OUTPUT`, a permission only system apps can hold.

There is one exemption that a sideloaded app can use, in `AudioPolicyService::updateUidStates_l`
(AOSP `frameworks/av`):

```cpp
} else if (mUidPolicy->isA11yUid(currentUid)) {
    ...
    if (isA11yOnTop) {
        if (source == AUDIO_SOURCE_VOICE_RECOGNITION || source == AUDIO_SOURCE_HOTWORD) {
            allowCapture = true;
        }
    }
}
```

`isA11yOnTop` is true when the UID of an enabled accessibility service has a process state
between `TOP` and `BOUND_FOREGROUND_SERVICE`. So the recipe is:

1. Be an **enabled accessibility service**.
2. Keep that process in a **foreground-service** state for the duration of the call.
3. Capture with the **`VOICE_RECOGNITION`** audio source.

Commercial recorders such as Cube ACR rely on the same accessibility-service approach on modern
Android. This project is an independent implementation written against the AOSP source.

### What that means for sound

The recording is the **microphone**, not the call stream. Your voice is clear; the other person
is whatever the microphone picks up from the earpiece. `GainProcessor` compensates with an
automatic leveller, but physics still applies:

- Speakerphone gives the best recording of the other person.
- Bluetooth or wired headsets keep their voice out of the microphone almost entirely.

## Privacy

- **No network access.** The manifest does not request `android.permission.INTERNET`, so the app
  cannot send anything anywhere.
- **The accessibility service sees nothing.** It declares no event types and
  `canRetrieveWindowContent="false"`
  ([accessibility_service.xml](app/src/main/res/xml/accessibility_service.xml)), so Android gives
  it no screen events and no window content. It exists only to qualify for the audio-policy
  exemption above.
- **Recordings are app-private.** They live in internal storage, are excluded from backups, and
  release builds are not debuggable, so they cannot be pulled over adb.
- **The diagnostic log has no personal data.** It records audio modes, call states and recorder
  results, never numbers or names.

### Permissions

| Permission | Needed for | Required? |
| --- | --- | --- |
| Microphone ("While using the app") | Recording | Yes |
| Accessibility service | Recording while a call is active | Yes |
| Phone state, call log, contacts | Number, name and direction on each recording | No |
| Notifications | "Recording" notification with a stop button, and failure alerts | No |

## Download

Get the latest APK from the
[Releases page](https://github.com/joroizin/call-recorder/releases/latest). There is nothing to
compile. See [Install](#install) for how to get it onto the phone.

Every release is signed with the same key. To check that an APK really comes from this project,
compare its signing certificate with the fingerprint below:

```sh
apksigner verify --print-certs CallRecorder-1.1.apk
```

```
SHA-256: c96ea60ff95c840895e416598b37290a28d0f8553f554916fb1bd95371e115bd
```

## Install

### Over USB or Wi-Fi with adb (recommended)

This is the most reliable route. You need a computer with
[Android platform tools](https://developer.android.com/tools/releases/platform-tools) and
**USB debugging** (or **Wireless debugging**) switched on in the phone's developer options.

```sh
adb install -r CallRecorder-1.1.apk
```

Apps installed this way are normally exempt from Android's "restricted settings" block, and in
testing adb also got past the Play Protect block described below.

### Directly on the phone

Open the downloaded APK and allow your browser or file manager to install apps when Android asks.
Because the app was not installed from an app store, Android then greys out its accessibility
toggle as a "restricted setting". To unlock it, open
**App info → ⋮ → Allow restricted settings**.

> [!NOTE]
> **If you see "App blocked to protect your device"**, you have hit Google Play Protect's enhanced
> fraud protection. In a growing list of countries it refuses to install any app that declares an
> accessibility service when the APK comes from a browser, a messaging app or a file manager,
> whatever the app does. The dialog has no "install anyway" option. Install with adb instead.

Then open the app and follow the setup checklist. It walks through each permission in the table
above.

## Build

You need JDK 21 and the Android SDK (Android Studio installs both). Then:

```sh
./gradlew :app:assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`.

### Signing

Out of the box, builds are signed with the Android debug key, which is fine for trying the app
out. A build signed with any key other than the project's cannot update an APK installed from
the Releases page, and the other way round. For a copy you intend to keep, sign with your own key so that later builds install as
updates. Create a keystore and add this to `local.properties` (which is git-ignored):

```properties
signing.storeFile=keystore/release.jks
signing.storePassword=...
signing.keyAlias=...
signing.keyPassword=...
```

**Keep that keystore safe.** An APK signed with a different key cannot update the installed app,
and uninstalling the app deletes its recordings.

## Project layout

```
app/src/main/java/io/github/joroizin/callrecorder/
  service/RecorderAccessibilityService.kt  call detection, foreground state, session lifecycle
  service/CallInfoResolver.kt              number / name / direction from the call log
  audio/CallRecorder.kt                    AudioRecord(VOICE_RECOGNITION) capture loop
  audio/GainProcessor.kt                   automatic gain (pure Kotlin, unit-tested)
  audio/M4aWriter.kt                       AAC-LC encoder + .m4a muxer
  data/                                    SQLite index, settings and retention, diagnostic log
  ui/                                      Compose UI: setup checklist, list + player, settings
```

## Troubleshooting

**Settings → Diagnostic log** records audio modes, call states and the result of every recording
(duration, raw input level, and whether Android reported the capture as silenced). Over USB the
same lines are in `adb logcat -s CallRec`.

A recording flagged as silent means the exemption was not in effect: check that the accessibility
service is still enabled (Android turns it off if the app is force-stopped).

## Known limits

- The other person is recorded through the microphone, so they are quieter than you, and barely
  audible when you use a headset.
- A recording interrupted by a crash or reboot is lost (the .m4a index is written at the end).
- Internet-call recording (off by default) is triggered by the audio mode alone, so it also fires
  for video meetings and anything else that opens a voice-call audio session.
- Recordings live in internal storage; use **Save copy** or **Share** to keep one elsewhere.
- Automatic deletion is on by default: recordings older than 90 days are removed unless you
  change **Settings → Keep recordings for**. Saved copies are not affected.
- The interface is English only for now.

## Contributing

Bug reports, device compatibility reports and pull requests are welcome. Please read
[CONTRIBUTING.md](CONTRIBUTING.md) first. To report a security or privacy problem, follow
[SECURITY.md](SECURITY.md) instead of opening a public issue.

## License

[MIT](LICENSE) © Jonathan Roizin
