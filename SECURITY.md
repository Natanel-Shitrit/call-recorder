# Security policy

Call Recorder handles sensitive data: recordings of phone calls, phone numbers and contact names.
Reports of security and privacy problems are taken seriously.

## Supported versions

Only the latest release and the `main` branch receive fixes.

## Reporting a vulnerability

**Please do not open a public issue for a security or privacy problem.**

Report it privately through GitHub: go to the repository's
[Security tab](https://github.com/joroizin/call-recorder/security) and choose
**Report a vulnerability**. This opens a private advisory that only the maintainer can see.

Please include:

- what the problem is and what an attacker could do with it,
- steps to reproduce it, or a proof of concept,
- the app version, phone model and Android version.

Do not include real call recordings or other people's personal data in a report.

This project is maintained by one person in their spare time. You can expect an acknowledgement
within about a week, and an honest assessment after that. If the report is confirmed, a fix will
be released and you will be credited in the release notes unless you prefer otherwise.

## What counts

Examples of problems that are in scope:

- another app or a person with brief physical access reading or exporting recordings, call
  details or the diagnostic log;
- the accessibility service being able to observe or act on more than documented;
- the high-quality capture service, which runs as the adb shell user through Shizuku, doing anything
  other than reading call audio during a call, or being usable by another app;
- any path by which data leaves the device without the user explicitly sharing it;
- phone numbers or names ending up in the diagnostic log or in logcat.

Out of scope: attacks that need a rooted or already-compromised phone, and the fact that the app
records calls at all, which is its purpose. The legal responsibilities of the person recording
are covered in the [README](README.md).
