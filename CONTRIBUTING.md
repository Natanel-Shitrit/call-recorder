# Contributing

Thanks for your interest in Call Recorder. This is a small project maintained by one person in
their spare time, so replies can take a while, but issues and pull requests are read and
appreciated.

By taking part you agree to follow the [Code of Conduct](CODE_OF_CONDUCT.md).

## Ways to help

### Report how it works on your device

The recording technique depends on Android audio-policy behaviour that phone makers can change,
so the most valuable contribution is a compatibility report. Open a
[device report](https://github.com/joroizin/call-recorder/issues/new?template=device_report.yml)
with your phone model, Android version and whether calls were recorded, even if everything
worked.

Reports about the optional high quality recording are especially useful, because it has been
tried on very few phones. You do not need Shizuku to find out whether your phone supports it: the
[README](README.md#troubleshooting) describes a probe that checks over adb.

### Report a bug

Open a [bug report](https://github.com/joroizin/call-recorder/issues/new?template=bug_report.yml)
and include the diagnostic log from **Settings → Diagnostic log → Copy**. The log contains only
technical events (audio modes, call states, recorder results) and never phone numbers or names,
but read it over before you post it.

**Never attach a call recording to an issue.** It contains other people's voices, and issues
are public.

Security and privacy problems should not go in public issues. See [SECURITY.md](SECURITY.md).

### Review the code

The code was written by an AI coding assistant and has not been reviewed by a human (see the
note in the [README](README.md)). Reading a file and reporting what looks wrong, risky or
needlessly complicated is a real contribution, even without a fix.

### Suggest a feature

Open an issue before writing code for anything larger than a small fix, so we can agree on the
approach first. A few things are deliberately out of scope:

- **Network access of any kind** (cloud upload, sync, analytics, crash reporting). The app has no
  internet permission and that is a core promise.
- **Root-only or system-app capture paths.** The app must keep working out of the box on a
  stock, unrooted phone. High quality recording through Shizuku is the one optional exception,
  and it stays optional.
- **Widening the accessibility service** so that it receives screen events or window content.

## Development setup

You need JDK 21 and the Android SDK. Android Studio provides both; open the project folder and
let it sync. From the command line:

```sh
./gradlew :app:assembleDebug        # build
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:lintDebug            # Android lint
```

No signing setup is needed: without a keystore configured, builds are signed with the Android
debug key. See the [README](README.md#signing) if you want to use your own key.

Call recording cannot be exercised on an emulator in any useful way. Test on a real phone with a
real call, and check the result in the diagnostic log.

## Pull requests

1. Fork the repository and create a branch from `main`.
2. Keep the change focused. One fix or feature per pull request is much easier to review.
3. Follow the existing style: official Kotlin code style (`kotlin.code.style=official`), four
   spaces, and comments that explain *why* rather than *what*.
4. Add or update unit tests when you change logic that can be tested off-device, such as
   `GainProcessor`.
5. Run the three Gradle commands above and make sure they pass. CI runs the same ones.
6. In the description, say what you changed, why, and which device and Android version you
   tested on.
7. If the change is visible to users, add a line under "Unreleased" in
   [CHANGELOG.md](CHANGELOG.md).

New dependencies need a good reason. The app is small, its only third-party code is the Shizuku
client library, and it should stay easy to audit. Code that runs in the Shizuku capture process
needs a particularly good reason: it has far more rights than the app itself.

## Translations

User-facing text is currently written inline in the Compose code rather than in
`res/values/strings.xml`, so the app cannot be translated yet. Moving those strings into
resources would be a welcome contribution; open an issue first to coordinate.

## License

By contributing, you agree that your contributions are licensed under the
[MIT License](LICENSE).
