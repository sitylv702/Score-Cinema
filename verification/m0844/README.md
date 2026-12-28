# NITEOWL TV M08.4.4

This is a device test build for com.niteowltv.player. The Android version code advances from 460 to 461. The source checkpoint for M08.4.3 is 54b8fede6a2e3ef8c5bfb4c6b1fd95a4d38e625a. Keep its installers and the original private signing kit separate from the new source.

## Build

Build the native player first, then the corresponding unified application. Use the project Gradle versions, Android SDK dependencies and JDK 17. The unified project consumes the two local release AARs. Signing still requires the original private key.

```sh
sh ./gradlew :app:bundleTvReleaseAar :app:bundleMobileReleaseAar
cd unified
sh ./gradlew :app:assembleTvRelease :app:assembleMobileRelease
```

This delivery used an incremental release build. The changed Kotlin files were compiled for each flavor against the existing matching modules. The new player classes were checked inside each AAR. The Cinema classes were checked in the unified compilation output, keeping every other On Demand Kotlin class unchanged. Gradle merged the resources and manifests and packaged the release variants. The signing key and development caches are excluded from this archive.

## What changed

- Moving through Game Day games starts a preview after 240 ms on the highlighted live game. OK tunes immediately. A switch cancels obsolete work, including lookup requests. Moving left and pressing OK quickly uses the highlighted event even before the timer expires.
- Search the four broadcast groups from the video panel. Only groups with results appear. The search covers the full eligible list, including later pages. Manual alternatives remain available with incomplete guide information. The unverified label describes uncertain event coverage. It does not mean the stream has failed.
- A verified manual choice can return for the same provider and event. A positive conflict prevents automatic reuse. Future games require separate event evidence. Learned history orders comparable channels within the existing priority tiers. A successful manual retry releases only that feed from the failure cooldown.
- The launcher now requests dedicated platinum icon, round icon and TV banner resources. Both the application and the exported player activity name the artwork. The main intent filter explicitly requests the new icon. Existing launcher resource names resolve to the new graphics. The package, activity and profile data locations are unchanged.
- Only the On Demand player uses the Cinema Pro overlay. Its time bar, remote and touch inputs call the existing playback functions. Skip appears when a marker is available. Episodes and Next Episode are limited to series. More retains the secondary controls. Narrow phones can scroll the action row horizontally.

## Reproducing the targeted checks

These fixtures live outside the production source sets. Use JUnit 4 and Robolectric API 35 with native graphics, the relevant release unit-test classpaths, resources, manifest, and the bundled compact owl asset. Set the environment variable D to a writable output folder to collect the rendered views.

- Run DayDiscoveryTest, DayMemoryTest, DaySwitchMatrixTest, AutoPreviewTest and DaySelectorTest on TV with DayPreviewTest, EventPriority348Test and Guardian339Test. Include the existing player test helpers. Run DaySelectorTest on mobile too. The fixtures cover all 41 scoreboard feeds plus 15 additional sports labels. They use controlled channel data and playback callbacks.
- Run CinemaProTest on each unified release test classpath. Set the JVM property device to tv or mobile. Repeat TV with uhd=true. The captures use a synthetic background so the fade, playback labels and focus indicator can be examined without a video service.
- Run LauncherUpgradeTest in a separate JVM per player flavor. Set oldApk and newApk to absolute paths to the signed M08.4.3 and M08.4.4 APKs of that flavor. It reads binary manifests and renders actual APK resources. Package replacement and preference retention use a simulated Android registry. Verify both signatures independently with apksigner.

## Physical checks still required

1. Record the existing launcher tile and a saved profile and playback position. Update the correct M08.4.3 installation in place. For an authorized ADB device, use `adb -s SERIAL install -r APK_PATH`. Keep the installed app, launcher storage and user data intact.
2. Inspect the existing Shield home tile and the full apps list before opening the app. Repeat on Android mobile. Compare both to the platinum art. Record any difference between a pinned tile and the apps list. A persistent stale image requires launcher-specific investigation.
3. Verify Home on a cold offline and online launch at both Shield display sizes, with no remote input. Recheck the profile and Continue Watching entry.
4. Move quickly across live games. Wait on one game, then use Left and OK. Try a known working unverified feed, Back, return to the same game and simulate an outage. Confirm the alternate feed and remembered channel against real programming.
5. Resume a movie and a series. Test the timeline, audio, subtitles, source changes, Skip, Next Episode and More. Confirm the controls disappear while playing, reappear on input and preserve the resume position after you leave.

Release approval depends on physical testing. The fixtures do not measure video quality, real network latency or launcher cache invalidation.

## Early access and live events

A scheduled start acts as display information. A live update must come from the event feed. A delayed, stale or pending event stays available for manual browsing. The manual player can open a permitted stream even without guide proof. Scheduled listings and potential broadcasts use separate labels. A confirmed future listing describes the schedule and says nothing about the video currently playing. The app continues to enforce provider access, family controls and hidden channels.

The early entry points use the existing event player and its opaque event token. Game Day keeps its in-place preview. Browsing a future matchup in Game Day does not tune a station until the user chooses one. The Game of the Week panel updates the existing text when the event identity and artwork are unchanged. A reported final starts the five-minute grace period. Removing a finished card does not release a working stream.

Run EventLifecycleTest, WeekLifecycleTest, GameHoldTest and EarlyAccessTest on TV. Run EarlyAccessTest on mobile as well. The last test uses a loopback playlist with no playable program and checks the exact Media3 request and navigation. Real-world broadcaster schedules and content are outside this fixture.

## Video checks

The app keeps Media3's native output surface and the existing decoder fallback. PictureOutput prevents the framework's default focus treatment from adding a tint on the video or its focus owner. Custom focus outlines are unaffected. The Game Day cover holds the artwork gradient, and opening the picker no longer requests window dimming. Cinema Pro avoids revealing its controls in routine buffering and health updates. No transfer function, color range, color space, HDR window mode or track resolution is forced. The existing multi-window resource budget and provider-controlled highlight quality still apply.

Use the bundled MP4 test files or regenerate them with sh make-signals.sh and FFmpeg with libx264 and 10-bit libx265 support. Run python3 check-signals.py with FFmpeg and ffprobe available to check the six frames per file and the HDR10 mastering and light-level metadata. VideoSignalsTest uses Media3 to inspect input signaling. It does not exercise a physical codec. BufferComparisonTest invokes the TV playback listener with a simulated buffering transition. Run this fixture once with the previous CinemaPlayer classes ahead of the current classes and the JVM option -Dbaseline=true. Run again with the current classes first and the property false. The baseline needs CinemaAction, CinemaIcons, CinemaPro and GoldTimeline for test linkage. Include only those helpers from the new output. Keep all new CinemaPlayer classes off the baseline classpath, including its nested callbacks.

On a physical Shield, compare the same scene, source, track, display mode, picture preset and connection on both releases. Use both resolution settings. Check a limited-range and full-range SDR reference, HDR10 and any supported dynamic HDR formats. Record the display-reported transfer mode and active decoder. Test HDR-to-SDR conversion using an SDR output. Evaluate ramps and near-black patches with controls hidden and after a buffering transition, switching between full screen and preview. Do not infer HDR output from an Android screenshot. Repeat on mobile with a supported source. Verify any embedded highlight or external handoff separately.
