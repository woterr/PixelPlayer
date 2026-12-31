# Pixel Jam

Pixel Jam is the server-backed listening room: a host creates a 6-character
code, anyone joins from any network, and every device plays the same queue.
Only control data crosses the wire — never audio.

## Firebase setup

1. Create a Firebase project.
2. Add **both** Android package names:
   - `com.theveloper.pixelplay`
   - `com.theveloper.pixelplay.debug`
3. Enable **Authentication → Anonymous**.
4. Create a **Realtime Database** and note its URL.
5. Deploy [`firebase/database.rules.json`](../firebase/database.rules.json).

The current build reads the connection values from `local.properties` so it can
compile before `google-services.json` exists:

```properties
FIREBASE_APP_ID=1:1234567890:android:abcdef
FIREBASE_API_KEY=AIza...
FIREBASE_PROJECT_ID=your-project
FIREBASE_DATABASE_URL=https://your-project-default-rtdb.europe-west1.firebasedatabase.app
```

When the `google-services.json` is added later, the Gradle plugin can replace the
manual `FirebaseApp.initializeApp` path; `FirebaseJamBackend` already uses an
existing app when one is present.

Without configuration the app still builds and runs: the Jam sheet explains that
the backend is not configured and every action fails with a clear message.

## What is implemented

- `data/jam/JamModels.kt` — room, queue, playback, member and lyrics DTOs plus
  RTDB value mapping.
- `JamCode` — 6-character unambiguous codes.
- `JamBackend` / `FirebaseJamBackend` / `UnconfiguredJamBackend`.
- `JamSessionManager` — room lifecycle, queue, lyrics publication and server
  clock interpolation.
- `JamTrackResolver` — per-device resolution of a `TrackRef` (same YouTube video
  first, local match second, YouTube search fallback).
- `JamPlaybackCoordinator` — host publishes track/state/position; guests resolve
  the track and correct drift above 800 ms.
- Jam UI: `QueueControlsToolbar` **Start Jam** action, `PixelJamSheet`,
  `PixelQrCode`, `SongShareSheet` (YouTube link + `pixelplay://` QR).
- Deep links: `pixelplay://jam?code=ABC123` and `pixelplay://track?yt=<id>`.
- Feature flags in `FeatureFlagsRepository`.

## Cross-device caveat

A room carries a `TrackRef`, not audio. YouTube tracks resolve on every device.
A local-only file resolves locally when the other user has the same file; if the
track exists on YouTube, the resolver matches it by title/artist/duration.
Otherwise the listener sees an "unavailable on this device" track and the host
can keep the queue Jam-safe.

## Next

- Firebase App Check (Play Integrity) before public rollout.
- Scheduled room/code cleanup (Cloud Functions, Blaze plan).
- Wear, widget and Android Auto surfaces.
- Word-level lyric alignment UI and tap-to-sync.
