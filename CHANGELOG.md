# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## Unreleased

Nothing yet.

## 1.1 - 2026-12-02

### Added

- **Settings → Keep recordings for**: recordings older than the chosen period are deleted
  automatically. Choices are 1, 3, 7, 30 or 90 days, 6 months, 1 year, 2 years, or forever.
  Shortening the period asks for confirmation when it would delete existing recordings.

### Changed

- The default retention is **90 days**. After updating from 1.0, recordings older than that are
  deleted the first time the app runs. Choose "Forever" to keep the old behaviour.

## 1.0

First public version.

### Added

- Automatic recording of phone calls on unrooted Android 12+, using an accessibility service
  and the `VOICE_RECOGNITION` audio source.
- Optional recording of internet calls, detected through the audio mode.
- Recordings list with search, playback, share, save a copy and delete.
- Call details (number, contact name, direction) taken from the call log.
- Automatic gain to lift the quieter side of the call, with selectable strength.
- Option to raise the call volume while recording.
- Setup checklist for permissions, and an on-device diagnostic log.
