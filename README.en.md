# magneto

*[Version française](README.md)*

A voice recorder for Android, as simple as the old tape recorders: a big red
button to record, a button to pause, and the list of recordings below. Tap a
recording to play it.

The app asks for nothing but the microphone, needs no account and sends
nothing anywhere: even transcription happens on the phone. It goes online for
two things only: checking at launch whether a newer version has been published
here, and downloading the transcription model once, if you use it.

## Install

Download `magneto-android.apk` from the
[latest release](https://github.com/nico579/magneto/releases/latest) and open
it on the phone (Android 8 or later). The first time, Android asks you to
allow installs from your browser or file manager.

After that, the app updates itself: at launch it offers the new version,
downloads it from GitHub, checks its SHA-256 hash and signature, then hands it
to the Android installer. Your recordings are kept.

## What it does

- Record, pause, resume, stop. The screen stays on while recording, and
  sleeps as usual while paused. Turn it off with the power button, or switch
  to another app, and recording goes on; a notification shows it, with its
  duration and Pause and Stop buttons.
- A level meter graduated in decibels, like a real tape recorder, and a timer
  that blinks while paused.
- Recordings are named after their date and time (`2026-12-04 14.32.05`), so
  they sort themselves; you can rename them.
- Play a recording and seek in the player bar.
- Share a recording (messaging, email, Drive...), save a copy elsewhere with
  "Save to…", delete.
- Transcribe a recording to text, on the phone itself.

Sound is recorded as AAC at 128 kbit/s, 44.1 kHz, mono, in an `.m4a` file
that any phone, PC or Mac can play. One hour weighs about 58 MB.

## Transcription

A recording's ⋮ menu offers "Transcribe". Speech is recognized by
[Whisper](https://github.com/openai/whisper), OpenAI's speech recognition
model, run on the phone's processor by
[whisper.cpp](https://github.com/ggml-org/whisper.cpp). The sound never leaves
the phone, and transcription works in airplane mode.

It needs the model first: 60 MB (the quantized "base" model), downloaded once
from the whisper.cpp repository on Hugging Face. The file is pinned to a
precise revision of that repository and checked against its SHA-256 hash
before use. The main menu can delete it to free the space; it is downloaded
again at the next transcription.

Transcription runs in the background, screen off included, with a
notification that shows progress and offers Cancel. You can start several:
they wait their turn. The text is stored next to the recording, in a `.txt`
file of the same name that follows it when you rename or delete it. "Show
transcription" displays, copies or shares it.

Whisper is given the phone's language. Sound is fed to it in slices of about
5 minutes, to fit in a phone's memory, each cut in a pause so that no word is
split in two. Expect about half the recording's length: on a Moto G8 Power,
5 min 40 s of speech are transcribed in under 3 minutes.

## Where recordings live

In the app's private folder, which other apps cannot see, so no storage
permission is needed. The trade-off matters: **uninstalling the app deletes
the recordings**. Share them or save them elsewhere first.

## Build

```
git clone --recursive https://github.com/nico579/magneto.git
cd magneto
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

You need JDK 17 or later (Android Studio's works) and the Android SDK.
whisper.cpp is a git submodule, hence `--recursive` (in an existing clone:
`git submodule update --init`); Gradle compiles it with the NDK and CMake,
which it installs itself if the SDK lacks them. The debug APK is called "magneto (test)" and installs next to the released app.

Every pull request runs the Android workflow (tests, lint, APK). A release is
published by pushing a tag equal to the `VERSION` file; the Release workflow
signs the APK with the project key and attaches it to the release.

## License

GPL v3, see [LICENSE](LICENSE). whisper.cpp, compiled into the app, is under
the MIT license, as is the Whisper model.
