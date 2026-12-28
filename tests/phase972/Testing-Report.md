# NITEOWL TV v1.9.7.2 Game Day testing

## Release

Compiled the updated Game Day handoff for Android TV and Android mobile. Both APKs use package `com.niteowltv.player`, version name `1.9.7.2` and version code **27**, up from 26. Android Build Tools verified the signatures and ZIP alignment. Each signature matched its corresponding approved v1.9.7.1 APK. Certificate SHA-256 is `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`. The source archive includes the handoff implementation, new test fixtures in code, the development checkpoint and this report.

## Automated results

| Variant | JVM and Robolectric tests | Failures / errors / skipped |
| --- | ---: | ---: |
| Android TV | 92 | 0 / 0 / 0 |
| Android mobile | 92 | 0 / 0 / 0 |

- A same-day upcoming Patriots–Bills fixture opened from a cached schedule. Its scheduled EPG entry identified the provider channel before the listed start. Game Day kept the upcoming status and Media3 requested a video segment from the local HLS server.
- Opening fullscreen kept the same PlayerView and player. During fullscreen, the fixture changed to LIVE and the provider guide changed to show the game airing. Returning to preview retained the same player, media item and channel.
- Switching the schedule to an unmatched upcoming fixture cleared its automatic preview. Find Broadcast listed the available channel by name. Searching left playback stopped until the user selected the channel, which opened fullscreen.
- Targeted availability tests covered future-date and completed events, stale schedules, unconfirmed dedicated feeds and an empty result. The existing regression tests covered matchup aliases, guide conflicts, sports filtering, connection accounting and recovery. Automatic pregame access requires a same-day event and verified channel evidence. What the channel actually shows before kickoff depends on the provider.
- The handoff’s indexed-feed test agrees with direct matching on its fixture. The handoff separately records an earlier 20,000-channel parity check. This release did not repeat that benchmark.

## Game Day loading and preview startup

Single wall-clock observations from the final Robolectric run. The fixture used local schedule files, an available subscription channel, a future guide entry and a local HLS server. Polling the main looper advanced its test clock, so these are host measurements. The schedule observation ends when the selected matchup text is bound in the view hierarchy.

| Observed interval | TV flavor | Mobile flavor |
| --- | ---: | ---: |
| Open Game Day → selected matchup bound | 361 ms | 373 ms |
| Selected matchup bound → player assigned and prepare requested | 333 ms | 311 ms |
| Selected matchup bound → local server received first video-segment request | 402 ms | 378 ms |

The last two rows share a starting point. Neither measures decoded video appearing on the screen. These samples provide no before/after comparison or estimate of live provider speed.

## Physical acceptance pending

An API 28 software emulator booted, but ADB timed out during installation of the TV APK. The device timing test did not run. First visible video frame, audiovisual continuity, real provider behavior, upgrade data retention and physical remote/touch behavior remain unverified. The source includes GameDayTimingTest for a device run with a controlled stream.

1. Install over v1.9.7.1. Confirm the saved provider and Favorites remain available.
2. On Shield, measure opening Game Day to the first visible matchup. Separately measure highlighting a verified upcoming game to the first moving preview frame. Repeat on a warm open and with live games on the board. Record channel, network and whether the schedule was cached.
3. Check that the upcoming game keeps its scheduled status before kickoff. Open fullscreen and return. At the verified LIVE update, watch for a blank frame, audio dropout or channel restart. Repeat on mobile.
4. Highlight two games quickly, confirm the final selection wins, then switch dates. Check that score-only updates preserve focus and video. Verify unmatched games offer Find Broadcast, and that browsing search results starts playback only after confirmation.

## SHA-256

- TV APK: `3c7b6088ca05736b91de330d306ce569edb8681923d037f4fd69104d3e479edc`
- Mobile APK: `62afad3631b899c4b6989f3c2aa698229bda81bd78432e75aff7ef6951677189`
