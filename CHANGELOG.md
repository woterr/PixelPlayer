# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.8.1-beta] - 2027-01-01

### Added
- **Theme studio:** Settings → Appearance → Theme studio sets the app's color, palette, contrast, pure black, corner roundness, motion, font and cover shapes, with a live preview. Themes can be saved, and shared by QR code, link or by tapping phones.
- **Effects:** Player colors that fade between songs, a cover shape for each song, flying hearts, rolling titles, covers that grow into the album page, springy touch, and a ripple when headphones or a speaker connect, a download finishes or a song is shared by tap. Each has a switch in Settings → Appearance → Effects and animations.
- **New controls:** A play button with a menu on albums and playlists, a + menu for playlists in the library, player buttons that make room for the pressed one, wide tabs, and a side bar for tablets.
- **Palette styles:** Rainbow, True Color, Close Match, Neutral, and Black & White.
- **New settings are marked** with a dot until they have been seen.
- **Automation:** Settings → Automation starts the last queue, liked songs or a playlist when a chosen Bluetooth device connects, with its own equalizer preset; a music alarm with repeat days, fade-in and snooze; and Wi-Fi downloads of liked songs and chosen playlists. Downloaded songs play from the phone.
- **Music haptics:** A button in every player style lets the phone thump with the kick and click with the snare. Beats are found in the sound itself and timed to when they are heard, so it also works with headphones. Accents hit harder than soft beats. Hold the button to set the strength.
- **Share from the player:** Every player style has a share button, and holding another phone against this one while the player is open plays the song there, without opening anything. The tap has a switch in Settings → Appearance → Effects and animations.
- **Tap to share:** With a share sheet open, hold another phone against this one to open the song, album, artist or playlist there.
- **Dock mode:** A screensaver for charging stands and docked tablets in five designs: Aurora, Poster, Turntable, Stage and Night clock. All take their colors from the cover and show karaoke lyrics. Pick one in Settings → Automation, or swipe while docked.
- **Music glance:** The playing song's cover on the always-on display, cut to the song's shape with its progress around it. Turned on in Android's accessibility settings, as only such a service may draw there. It cannot read the screen.
- **YouTube Music sync:** Optional two-way sync of likes and playlists with the connected account, and plays added to its history.
- **Playlist import:** From a Spotify account (own playlists, with your own client ID) or a CSV file from Exportify, TuneMyMusic or Soundiiz.
- **Android Auto:** Search also finds YouTube Music songs, albums, artists and playlists, and "play …" requests from an assistant work.
- **Monthly recap:** A picture with the month's top songs and artists to share, from the Stats screen.
- **What's this song?** A button on Search that opens Google's sound search or Shazam.
- **Player Styles (Koda port):** Editorial, Gesture, Canvas, Bento, Sticker, Morph, Dial and Hero next to the Classic player. Pick one in Settings → Now Playing, or by holding the cover in any of the new styles.
- **Spin (Koda port):** A spinning cover drum, opened from the dice button on Home, that picks what plays next.
- **Song options in the player:** A ⋮ button for playlists, queue, download, album, artist, ringtone, delete and details.
- **Faster YouTube songs:** Songs start in about a second instead of several, and the next two are looked up ahead so skipping is quick.
- **Today's Mix:** One new mix of 30 songs a day in place of Your Mix and Daily Mix: about half are songs you play often, some you have not heard in a while, and the rest are new ones similar to them. It says what it is built around and why a song is in it, stays the same until 4 in the morning, and can be saved as a playlist or swapped for another.
- **Copy link:** The share sheet copies the song's YouTube Music link. Local files are matched by title, artist and length.
- **Artist pages:** Photo, story, monthly listeners, top songs, albums, singles, videos and similar artists from YouTube Music, above what is in the library.
- **YouTube links:** Settings → YouTube shows whether YouTube Music links open in PixelPlayer and leads to Android's switch for it.
- **Search:** YouTube Music albums, artists and playlists with their songs, live suggestions, recent searches that can be deleted, and a notice with a retry when YouTube Music cannot be reached.
- **Pixel Jam (foundation):** Firebase-backed listening rooms with 6-character codes, collaborative/host-only modes, queue and participant state, server-clock playback sync, shared synced lyrics, and a Start Jam action in the queue toolbar.
- **Jam sharing:** `pixelplay://jam` and `pixelplay://track` deep links, pixel-style QR codes, and a song share sheet that shares the YouTube link plus a PixelPlayer QR.
- **Letter-by-letter lyrics:** An on-device speech model listens to the song and times every letter of its lyrics, also for lyrics without any timing. Works for local, YouTube and cloud songs; replaces the approximate "Auto word timing". The model (328 MB) is downloaded on first use.
- **Written lyrics:** Songs without lyrics can have them written from the audio on the device (another 250 MB). Expect some wrong words.
- **Tap to sync:** Set the time of each line by tapping along.
- **Voice:** start/join/leave Jam, list listeners, and lyric-timing intents.
- **Feature flags & design tokens:** local `FeatureFlagsRepository`, Experimental Settings toggles, and an `AppGradients` token layer.
- **Streaming Quality System (LastWave port):** Quality tiers (auto, 360p video, 128 kbps, 192 kbps, 256 kbps, lossless) with a lossless addon backend, per-song manual overrides tracked by a `tt` URI qualifier, quality badges, and a YouTube-quality settings sheet.
- **YouTube Downloads (LastWave port):** Download any YouTube song at the configured tier — tier waterfall through the lossless addon with Atmos veto and duration guards, DASH segment fetching, WebM→Ogg remuxing ("PixelPlayer" vendor), FLAC unwrapping, TagLib embedding, and MediaStore insertion with progress/cancel/reconnect notifications.
- **AI Playlist Generator Rework (LastWave port):** The AI playlist creation dialog now offers LastWave's music-source menu — top tracks, recent listens, song radio, similar artists, genre/tag, My Mix, recommendations, never heard, and your YouTube library — all fed by YouTube Music and funneled through the existing Gemini pipeline. Saved AI playlists built from YouTube keep resolving across restarts.
- **Discover Home Section:** A YouTube Music recommendations shelf on Home (history-seeded radio + home feed + charts), refreshed every session.
- **YouTube Connection:** Connect a YouTube Music account to personalize the home feed, mixes, listening history and generator sources.

### Changed
- **Webm→Ogg Remuxer:** Ogg comment vendor string is now `PixelPlayer`.
- **InnerTube Client:** Extended with charts, history, song radio, playlist paging, home-mix summaries and anonymous fallback pools.

### Fixed
- **Artists from search:** Tapping an artist opens their full page. Names spelled differently from YouTube's, or several artists in one, are found too, and the page says when YouTube can't be reached.
- **Artist names:** Songs saved with a dot or a play count as their artist get the right name.
- The mix on the home page was made anew at every start and hardly differed from day to day, and skipped songs were chosen more often.
- YouTube songs that kept loading or never started: they were requested in a way YouTube slows down.
- YouTube songs that showed up without their album or artist.
- Opening an artist or album from the page of another one showed the old page, and links opened behind the player.
- Tapping the cover of a YouTube song without a known album opened one page with all such songs. Its real album is looked up now.
- The player could stay half open after swiping back.
- **Share sheet:** Opens at once. Its QR code was drawn as up to 100,000 pieces in every frame, which froze the app for seconds, and NFC calls no longer hold up the screen.
- **NFC links:** Links from tags and other phones open again on Android 17, which only hands them to protected screens.
- **Tap to share:** Google's own exchange between phones no longer answers in place of the app.
- **NFC tags:** Writing a tag from the share sheet no longer closes the app.
- **Player colors:** The player no longer stays in the app's colors after a start.
- **Search:** Several words now match in any order across title, artist and album; accents, apostrophes and punctuation no longer matter; Hindi and other scripts match whole words; the best match is listed first. Pressing search keeps what was typed instead of replacing it with an earlier search, and the search no longer stays in its loading state.
- **Lyrics Search:** LRCLIB exact lookups no longer send a blank album or an out-of-range duration, which made lyrics searches for newly downloaded tracks fail with HTTP 400. Tracks whose duration is still unresolved are now matched by title and artist instead of being discarded.
- **Progressive Karaoke Lyrics:** Line-synced lyrics now sweep with the vocals again — LastWave's karaoke contract (a row's end implied by the next row's start, ease-out fill, wrapped rows filled in reading order) is applied to rows without word timing instead of a static highlight. Word-synced rows keep their per-syllable fill, and the new sweep shares the same renderer and refresh-rate glide.

## [0.7.5-beta] - 2026-06-13

### Added
- **Google Drive:** Added Google Drive support and improved player lifecycle management.
- **AI Lyrics:** Integrated AI lyrics translation logic in `LyricsStateHolder` and user preferences.
- **Gemma:** Deleted old Gemini model IDs and integrated Gemma model support.
- **Wear OS:** Added wear lyrics translation/romanization preferences and album art background.
- **Diagnostics:** Added a lag diagnostic tool.
- **Search:** Added multi-selection support to the Search screen.
- **UI:** Added outlined button style for AOD screen.
- **Connectivity:** Added support for HTTP URLs on local-network Navidrome and Jellyfin hosts.
- **Localization:** Added Arabic and Turkish language support, and unrecognized languages.

### Changed
- **Battery Optimization:** Drastically reduced battery consumption via audio offload and adaptive UI polling.
- **Queue System:** Refactored shuffle, queue reordering, and playback orchestration to `QueueStateHolder` using explicit queue indices.
- **Transitions & Animations:** Implemented Material 3 Expressive motion curves for player, queue sheet, and screen transitions.
- **Architecture:** Decomposed `MusicService` and modularized `PlayerViewModel` state listeners.
- **Library Sync:** Optimized library sync with throttled scans and faster artwork loading.
- **Database:** Migrated database to version 42 and updated Navidrome schema.
- **Equalizer:** Added "Save New" action and improved layout.
- **Localization:** Refactored app localization, resource cleanup, and UI text wrapping.
- **Dependencies:** Bumped dependencies including `kotlinx-collections-immutable`, `okhttp`, and Gradle plugins.

### Fixed
- **Playback:** Resolved buffering issues, song skipping lags, and unnecessary recompositions during playback.
- **Media Store Sync:** Improved MediaStore URI resolution, external song deletion, and Android 11+ storage volume resolution.
- **Lyrics & Metadata:** Fixed Chinese lyrics detection, pinyin tone suffixes, and batch metadata/artwork editing consistency.
- **Wear OS:** Resolved memory issues and state persistence.
- **UI:** Fixed marquee text fade glitches, navigation bar corner behavior, blur issues, scrollbar bugs, and layout/padding insets.
- **Other:** Fixed backup playlist update issues and startup AI provider errors.

### New Contributors
- @YtMechnij made their first contribution in https://github.com/theovilardo/PixelPlayer/pull/2106
- @juinc made their first contribution in https://github.com/theovilardo/PixelPlayer/pull/2109
- @ZL114514 made their first contribution in https://github.com/theovilardo/PixelPlayer/pull/2159
- @aliabbasov99 made their first contribution in https://github.com/theovilardo/PixelPlayer/pull/2262
- @Hisham-Alzamzami made their first contribution in https://github.com/theovilardo/PixelPlayer/pull/2335


## [0.7.0-beta] - 2026-05-25

### Added
- **Wear OS:** Music transfer, local playback, queue synchronization, and remote control from the watch.
- **AI:** Groq AI and OpenRouter (experimental) with token optimization and AI-powered playlist generation.
- **Cloud & Streaming:** Jellyfin support.
- Direct song synchronization from server albums in Navidrome.
- Standardized branding for NetEase Music.
- **Lyrics:** Synchronized translation with a dedicated toggle and Kugou LRC format support.
- Text alignment customization and improvements to TTML parsing.
- Advanced romanization for Japanese characters.
- **UI/UX:** Redesigned queue sheet and "Recently Played" pills with a dynamic palette.
- Marquee support for long titles and a compact mode for the navigation bar.
- New horizontal timeline for monthly statistics and multi-artist support.
- **Telegram:** Native support for topics, playlist display, and reactive updates.

### Changed
- **Audio Engine:** Complete overhaul with support for MIDI, improvements to ALAC/M4A/Opus, and decoder optimization (including Samsung-specific decoders).
- **Energy Efficiency:** Drastically reduced battery consumption and thermal optimization through UI task gates.
- **Database and Cache:** Massive optimizations to queries, cover art cache controller v3, and support for Scoped Storage.
- **Startup:** Improved load times through optimized generation of Baseline Profiles.
- Project license changed from MIT to Proprietary License.

### Fixed
- **Playback:** Fixed stuttering in Opus/MP3, errors in ReplayGain during crossfades, and flickering during album art changes.
- **Navigation:** Fixed navigation loops in Telegram and improved screen entry/exit animations.
- **Stability:** Eliminated crashes on Android 12+, fixed memory leaks (ANRs), and improved exception handling in background services.
- **Security:** CI hardening, encryption of cloud storage credentials, and media server access control.

### Localization
- 🇪🇸 **Spanish** | 🇫🇷 **French** | 🇷🇺 **Russian**
- 🇨🇳 **Simplified Chinese** | 🇮🇩 **Indonesian** | 🇮🇹 **Italian** | 🇩🇪 **German**

## [0.6.0-beta] - 2026-03-05

### Added
- Added Android Auto support through Media3 `MediaLibraryService`.
- Added Wear OS companion support, including watch transfer and playback controls.
- Added cloud provider expansions: Telegram playlist management, NetEase sync improvements, QQ Music integration, Subsonic/Navidrome, and Google Drive streaming (WIP).
- Added a modernized backup/restore system (v3), account management, and persistent queue restoration.
- Added smarter lyrics workflows (manual fallback search + storage refactor), Recently Played, and new multi-selection flows (songs/albums/playlists).
- Added home and UI customization features: collage patterns, quick settings tiles, expressive scrollbar refinements, and new widget styles.

### Changed
- Reworked player architecture and interaction model (unified player sheet refactors, predictive back handling, gesture tuning).
- Redesigned key surfaces including Lyrics, Cast, Artist, Genre, and Daily Mix experiences.
- Refined library/search/navigation behavior with safer navigation APIs and better state restoration.
- Improved audio compatibility and metadata handling (JAudioTagger fallback, URI handling, surround/noisy behavior).
- Expanded integration UX across Telegram/NetEase/QQ login and sync flows.

### Fixed
- Fixed multiple queue/shuffle edge cases (anchored shuffle, start-at-zero shuffle, queue synchronization).
- Fixed playback interruption behavior when headphones disconnect and resolved foreground service start restrictions.
- Fixed Cast-related crash cases and improved cast reliability.
- Fixed Sleep Timer UI issues, files tab navigation, album artist crash, and state-sync regressions in settings/reorder flows.
- Fixed release build stability (`R8`) and numerous UI polish issues across bottom sheets and controls.

### Performance
- Reduced recompositions and state overhead across Player, Library, Queue, and detail screens.
- Improved startup behavior (eliminated blank flash and deferred heavy Telegram native loading off main thread).
- Optimized folder/genre/artist loading, bottom navigation responsiveness, and gesture fluidity.
- Reduced CPU/main-thread pressure and improved service/widget runtime efficiency.
- Reduced APK size using ABI splits, downloadable fonts, and SDK cleanup.

### New Contributors
- @ThatOneCalculator
- @ryan7zoom
- @LarveyOfficial
- @Dv1101
- @Sincere-Bhattarai

## [0.5.0-beta] - 2026-01-14

### Added
- Implemented 10-band Equalizer and effects suite (feat: @theovilardo)
- Added M3U playlist import/export support (feat/fix: @lostf1sh, @theovilardo)
- Integrated Deezer API for artist images (feat: @lostf1sh)
- Added Gemini AI model selection, system prompt settings, and AI playlist entry point (feat: @lostf1sh, @theovilardo)
- Added sync offset support for lyrics and multi-strategy remote search (feat/fix: @lostf1sh, @theovilardo)
- Added Baseline Profiles for improved performance (feat/fix: @theovilardo, @google-labs-julesbot)
- Added support for custom playlist covers

### Changed
- **Material 3 Expressive UI**: Modernized Settings, Stats, Player, Bottom Sheets, and dialogs (refactor: @theovilardo, @lostf1sh)
- **Library Sync**: Rebuilt initial sync flow with phase-based progress reporting and linear indicators (feat: @lostf1sh)
- **Settings Architecture**: Introduced category sub-screens and improved navigation handling (refactor/fix: @theovilardo)
- **Queue & Player**: Decoupled queue updates from scroll animations, added animated queue scrolling (feat/fix: @lostf1sh, @theovilardo)
- Improved widget previews and case-insensitive sorting logic (feat/fix: @lostf1sh, @google-labs-julesbot)

### Fixed
- Fixed casting stability, queue transitions, and reduced latency (fix: @theovilardo)
- Fixed delayed content rendering and unwanted collapses in Player Sheet (fix/refactor: @theovilardo)
- Fixed reordering issues in queue
- General crash fixes and minor UX improvements (fix: @lostf1sh, @theovilardo)

## [0.4.0-beta] - 2025-12-15

### Added
- Major navigation redesign
- New file explorer for choosing source directories
- Landscape mode (thanks to "leave this blank for now")
- New Connectivity and casting functionalities
- Seamless continuity between remote devices
- Gapless transition between songs
- Crossfade
- New Custom Transitions feature (only for playlists)
- Keep playing after closed the app
- UI Optimizations
- Improved stats feature
- Redesigned Queue control with more features
- Improved different filetypes support for playing and metadata editing
- Improved permission controller
- Minor bug fixes

## [0.3.0-beta] - 2025-10-28

### What's new
- Introduced a richer listening stats hub with deeper insights into your sessions.
- Launched a floating quick player to instantly open and preview local files.
- Added a folders tab with a tree-style navigator and playlist-ready view.

### Improvements
- Refined the overall Material 3 UI for a cleaner and more cohesive experience.
- Smoothed out animations and transitions across the app for more fluid navigation.
- Enhanced the artist screen layout with richer details and polish.
- Upgraded DailyMix and YourMix generation with smarter, more diverse selections.
- Strengthened the AI assistant to deliver more relevant playback suggestions.
- Improved search relevance and presentation for faster discovery.
- Expanded support for a broader range of audio file formats.

### Fixes
- Resolved metadata quirks so song details stay accurate everywhere.
- Restored notification shortcuts so they reliably jump back into playback.

## [0.2.0-beta] - 2024-09-15

### Added
- Chromecast support for casting audio from your device (temporarily disabled).
- In-app changelog to keep you updated on the latest features.
- Improved lyrics search
- Support for .LRC files, both embedded and external.
- Offline lyrics support.
- Synchronized lyrics (synced with the song).
- New screen to view the full queue.
- Reorder and remove songs from the queue.
- Mini-player gestures (swipe down to close).
- Added more material animations.
- New settings to customize the look and feel.
- New settings to clear the cache.

### Changed
- Complete redesign of the user interface.
- Complete redesign of the player.
- Performance improvements in the library.
- Improved application startup speed.
- The AI now provides better results.

### Fixed
- Fixed various bugs in the tag editor.
- Fixed a bug where the playback notification was not clearing.
- Fixed several bugs that caused the app to crash.

## [0.1.0-beta] - 2024-08-30

### Added
- Initial beta release of PixelPlayer Music Player.
- Local music scanning and playback (MP3, FLAC, AAC).
- Background playback using a foreground service and Media3.
- Modern UI with Jetpack Compose, Material 3, and Dynamic Color support.
- Music library organization by songs, albums, and artists.
- Home screen widget for music control.
- Real-time audio waveform visualization.
- Built-in tag editor for song metadata.
- AI-powered features using Gemini.
- Smooth in-app permission handling.
