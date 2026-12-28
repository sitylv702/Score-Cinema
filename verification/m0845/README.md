# M08.4.5 verification

This source was built from M08.4.4 at commit `92b3ef95d84cccc9df5b92d92921349f3da596fc`. Android version code 462 follows 461. The checkpoint and its signed builds remain separate. No signing key is included.

## Shared sports switching

Home's Left/Right handler and Game Day's settled scoreboard highlight enter `EventTuner.switchRows` in EventPlayer.kt. A Game Day manual preference can supply a saved station. Both use the current lineup, guide, event evidence, health, Home tier ordering and tuner memory. The shared index is keyed by lineup identity. Its short-lived matching cache stores evidence only. Access, recovery blocks, health and ranking are evaluated for the request. Replacing the guide or lineup invalidates reuse. Cancellation checks run during matching.

Both call `GameSwitch.start`. Its `applyRoute` updates the owning screen and calls `PlayerActivity.tune`. The same pending switch, first frame, timeout, same-game fallback and rollback functions run for both. The original player's account reservation stays in use while resolving the destination. Game Day's existing 240 ms highlight dwell handles rapid key input. A new highlight cancels obsolete work. It can also supersede a pending handoff while retaining the last rendered game's return route.

The manual selector can display an active route, a cached list, a small provisional sample, ranked matches and the full searchable catalog. The worker labels listing evidence. A potential channel remains selectable without a confirmed listing. The manual browser is independent of automatic tuning. A successful explicit selection still uses the existing Game Day memory.

## Timing and integration checks

SportsTimingTest compares six identical event fixtures per variant with independent copies of the same 4,000-entry lineup and 502 listings. It alternates measurement order, records one cold and three warm samples per event and probes reuse with simultaneous requests. Data preparation and player construction are excluded. System.nanoTime measures code on the host. The measurements do not include display refresh, remote radio latency, the highlight dwell, network throughput, buffering or decoder startup. The 56-label stress fixture uses a controlled transport.

GameSwitchParityTest uses local HLS requests. RemoteParityTest drives the Home remote handler and Game Day highlight path. Their error and first-frame callbacks are simulated. PartialSelectorTest changes ranking while the chooser remains open, then selects or cancels before scanning completes. The retained milestone tests cover priorities, manual memory, early access, event lifecycle and recovery. See results.txt for selected output.

## Continue Watching

The TV activity assigns Android input to the WebView. The resume dialog owns button focus inside the page. Cancel and Back restore the originating card. Incoming carousel changes defer while the dialog is visible.

ResumeFocusTest uses the real TV activity and bridge in a simulated Android window, with WebView layout and focus callbacks supplied for the missing renderer. HomeResumeTest covers the Home intent and card restoration. CheckShieldResume.cjs separately runs the production HTML, CSS and JavaScript in Chromium with local data and a controlled native bridge. It checks the starting button, displacement attempts, arrow navigation, resume offset, restart, profile safety and cancel behavior. No real provider or media playback is required. Run it with Node.js, Playwright and CHROMIUM set to the local executable, passing a temporary output directory.

## Remote behavior

A newly visible alert cannot take focus. A clean Menu press and release selects Dismiss. Left or Up moves to Watch Now when available. Right or Down moves to Dismiss. Center and the two Android Enter variants confirm on release. Back exits alert selection. Normal player controls keep their existing actions until the viewer enters the alert. Volume remains with Android. The original on-screen buttons are still available for touch.

Watch Now uses a second player when playback and capacity allow it. An arrow selects a pane and OK expands it. Arrows can switch the expanded pane and OK returns to two panes. Back from either view closes the temporary pair, releases only the extra player and restores the original player's audio, framing and focus. If pairing is unavailable, the alert cannot substitute the new broadcast for the original one.

## Targeted checks

The fixtures here supersede prior alert input expectations involving Up to enter or direct channel replacement. The older milestone files are retained for historical reference. This directory contains test-only files, outside the production source sets.

Run the native JUnit 4 test classes against each native release variant, with the project's Kotlin test friend path, Android unit test resources, Robolectric API 35, native graphics and the variant's generated BuildConfig. Run ResumeFocusTest with the unified TV activity on the test classpath. Set D to an optional capture directory for native PNGs.

- RemoteSweepTest exercises the real popup handler with Android key codes 0 through 318. The passive and focused loops check button callback counts, repeated key events, orphan releases, focus and bounds. Controls that the OS intercepts before dispatch can only be simulated at this boundary.
- AlertKeysTest supplies a controlled NFL matchup, guide and preferences to SportsDirector. It dispatches keys through PlayerActivity and checks repeated or overlapping presses, cancellations, mismatched devices, lost focus, replacement, expiration and both choices.
- AlertPairTest drives FightAlertView and two Media3 players with a local, empty HLS playlist. It checks player identity, original media item, no media transitions, focus, volume, layout, resize mode and connection count. The other scenarios check dismissal, paused playback and a one-stream account.

- PairFullscreenTest exercises both fullscreen panes and a secondary failure with controlled players and the production layout.

Robolectric shadows the Activity focus property independently of its window. The fixtures forward actual global focus changes to that property and assert directly against the view hierarchy. Framework diagnostics about the absent media metrics service are expected in this environment. See results.txt for selected assertions.

## Build and device check

Use the existing JDK 17 Android setup. The unified application consumes the native player libraries. The delivered APKs used incremental Kotlin compilation for the changed files and Gradle assembly of both release variants. The original signer must be supplied separately to sign another build.

```sh
sh ./gradlew :app:bundleTvReleaseAar :app:bundleMobileReleaseAar
cd unified
sh ./gradlew :app:assembleTvRelease :app:assembleMobileRelease
```

On hardware, install the matching update over M08.4.4 without clearing data. Use a provider with two available streams to test live audio and video, and repeat with a one-stream limit. Confirm that the remote's Menu button actually reaches the app, test long presses and Back in both panes, and check the direct touch actions on a phone. The host tests cannot certify a physical remote, a real provider or simultaneous hardware decoding.
