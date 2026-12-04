# magneto

*[Version française](README.md)*

A voice recorder for Android, as simple as the old tape recorders: a big red
button to record, a button to pause, and the list of recordings below. Tap a
recording to play it.

The app asks for nothing but the microphone, needs no account and sends
nothing anywhere. Its only network access checks, at launch, whether a newer
version has been published here.

## Install

Download `magneto-android.apk` from the
[latest release](https://github.com/nico579/magneto/releases/latest) and open
it on the phone (Android 8 or later). The first time, Android asks you to
allow installs from your browser or file manager.

After that, the app updates itself: at launch it offers the new version,
downloads it from GitHub, checks its SHA-256 hash and signature, then hands it
to the Android installer. Your recordings are kept.

## What it does

- Record, pause, resume, stop. Recording goes on with the screen off or in
  another app; a notification shows it, with its duration and Pause and Stop
  buttons.
- A level meter graduated in decibels, like a real tape recorder, and a timer
  that blinks while paused.
- Recordings are named after their date and time (`2026-12-04 14.32.05`), so
  they sort themselves; you can rename them.
- Play a recording and seek in the player bar.
- Share a recording (messaging, email, Drive...), save a copy elsewhere with
  "Save to…", delete.

Sound is recorded as AAC at 128 kbit/s, 44.1 kHz, mono, in an `.m4a` file
that any phone, PC or Mac can play. One hour weighs about 58 MB.

## Where recordings live

In the app's private folder, which other apps cannot see, so no storage
permission is needed. The trade-off matters: **uninstalling the app deletes
the recordings**. Share them or save them elsewhere first.

## Build

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

You need JDK 17 or later (Android Studio's works) and the Android SDK. The
debug APK is called "magneto (test)" and installs next to the released app.

Every pull request runs the Android workflow (tests, lint, APK). A release is
published by pushing a tag equal to the `VERSION` file; the Release workflow
signs the APK with the project key and attaches it to the release.

## License

GPL v3, see [LICENSE](LICENSE).
