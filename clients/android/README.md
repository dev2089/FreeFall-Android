# FreeFall for Android

Native Android client for FreeFall, designed for Android 11 (API 30) and newer.
The prototype provides an on-phone action agent with provider presets,
continuous voice input while its foreground service is active, screen
understanding, and Accessibility-based app control. The user starts and stops
the session; the client does not ask before each planned action. Android's own
permission dialogs, microphone indicator, and foreground notification remain
in control.

This is an experimental prototype, not a release. It currently contains direct
provider adapters, encrypted key storage, a one-action-at-a-time screen/action
loop, continuous speech recognition, and an Android stop notification. It does
not yet implement FreeFall's shared-brain WebSocket protocol or have a passing
Android build/device test. Those are release blockers, not implied features.

## Storage and build

Keep source, Gradle caches, Android SDK packages, and build outputs on the
removable SD card where supported. The installed Android package and its private
runtime data remain managed by Android and use some internal storage.

The Android project is standalone under `clients/android`. Build it with the
Gradle wrapper from this directory after installing the Android SDK platform
required by `app/build.gradle.kts` and its compatible build tools:

```sh
sh gradlew --no-daemon --stacktrace :app:assembleDebug
```

Set `ANDROID_HOME` and `GRADLE_USER_HOME` to directories on the SD card before
building. CI builds use the pinned Gradle wrapper and Android SDK packages.
The APK and app-private runtime data are still installed to internal storage by
Android; external-storage preference applies to source, SDK, caches, and builds.

## Provider data

Provider profiles currently support OpenAI, Anthropic, Google Gemini,
OpenRouter, and a custom OpenAI-compatible HTTPS endpoint. API keys are user-
supplied. The app encrypts them with Android Keystore and does not log them.
Android speech recognition transcribes voice and may use a network service. For
each request, transcript, a downscaled screenshot, and visible Accessibility
text go to the selected named provider or custom HTTPS endpoint; the API key is
sent there too. Password fields are excluded from Accessibility text and their
detected bounds are masked in screenshots, but other screen content is not
redacted and may still show private information.
Provider retention, privacy, and charges depend on that endpoint. Avoid
sensitive screens.

The app does not ask before each action. Android permission screens and the
ongoing microphone notification remain active. Stop from the app or
notification; an action already dispatched to Android may still finish and
cannot necessarily be undone. Thermal and low-memory guards pause work under
pressure. GPU utilization is not consistently exposed to ordinary Android apps,
so live GPU monitoring is not promised.

Screen images are limited to a 960-pixel longest edge. After a request, the
agent continues until it reports completion, encounters a technical/resource
failure, or the user stops it; every planning turn can incur provider charges.
It checks Android's low-memory and thermal state between turns and slows its
action pace under moderate thermal load. This cannot guarantee that every
device/app stays responsive; real-device testing on supported Android versions
is a release blocker.

## Release gate

The first public APK is held until all of these pass:

1. Build, static analysis, and unit tests pass from a clean checkout.
2. FreeFall protocol fixtures validate, including Android platform behavior.
3. Fake-provider and fake-screen tests cover action parsing and stop behavior.
4. Android 11 physical-device checks cover accessibility setup, screen capture,
   microphone foreground service, interruption, stop, and memory/storage use.
5. Provider tests cover malformed replies, network loss, and secret redaction.
6. Independent code and security reviews have no unresolved critical or high
   severity findings.
7. A documented comparison evaluates the Android client against FreeFall and
   Skydive feature by feature, records limitations, and scores each category.
8. The release APK is signed, checksummed, and reproducible from the published
   source workflow as closely as Android build tooling permits.

Each failed check is fixed and the full affected test set is rerun. A numeric
10/10 is reported only when every release-gate item has recorded evidence; it
does not mean every Android app or screen is universally controllable.
