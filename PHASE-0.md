# NITEOWL TV · Phase 0
November 30, 2026

## Recovery and baseline

The private 1.0.0 backup contains the five requested originals, their SHA-256 manifest and the recovered debug keystore. Each archived original was compared byte for byte with its input. Both original APK hashes match the prior report. The build-checkpoint ZIP contains stages 01 through 06. Keep the private backup restricted to people authorized to sign updates.

The separate development project starts at the recovered 1.0.1 checkpoint (version code 2). The original 1.0.0 source was extracted into a new directory and the previous session's 1.0.1 changes applied over it. Every project file was checked against that checkpoint. Artwork, resources, manifests and the package name match 1.0.0. Phase 0 introduced no screen changes. Open the NiteOwl directory in Android Studio.

## Verification

Both 1.0.0 and 1.0.1 TV and mobile debug APKs were built using JDK 17, Gradle 8.9 and the recovered API 35 SDK. Each rebuilt APK passed APK Signature Scheme v2 verification. Every DEX file and compiled resource table matched the corresponding recovered APK. The Android package is com.niteowltv.player. The original and current debug signing certificate SHA-256 is 9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837.

The 1.0.1 TV instrumentation APK also compiled. Five provider and connection tests passed on each variant. Six guide/limit and three navigation tests per variant failed during Robolectric startup because its instrumented Android 9 runtime was unavailable. Their assertions did not run. The prior 1.0.1 archive contains a separate successful 14-test result. Live account playback, physical device upgrades, TV remote behavior and simultaneous decoder capacity were not verified on hardware in Phase 0.

To reproduce the build with the original identity, set ANDROID_USER_HOME to the private backup's extracted signing directory for the Gradle invocation. Use JDK 17, install Platform 35 and Build Tools 35.0.0, then run from NiteOwl:

    ./gradlew :app:assembleTvDebug :app:assembleMobileDebug :app:assembleTvDebugAndroidTest
    ./gradlew :app:testTvDebugUnitTest :app:testMobileDebugUnitTest

The first online build needs Gradle and Maven dependencies, including Robolectric's instrumented SDKs for the tests. Keep the key out of the source tree.

## Findings

| Area | Evidence in source | Status |
|---|---|---|
| One-stream cap | In 1.0.0, the subscription form defaults to one and Catalog.kt takes the smaller of that and the provider's count. The device calculation also takes the lowest supported instance count across eligible codecs. | The recovered 1.0.1 code migrates the old Xtream default, uses the provider allowance and revises the device estimate. Actual simultaneous decoding remains device-dependent. |
| Missing TV listings | In 1.0.0 the XMLTV parser expects matching channel IDs and a narrow timestamp format. | The recovered 1.0.1 code adds channel-name matching, handles more timestamp forms, and displays Pacific time. An XMLTV programme with no stop time and no following event is still discarded by GuideReader.kt. |
| Favorites and recent channels | Catalog.kt derives the station key from the entire stream URL. PlayerActivity.kt uses that key for favorites and recents. | In 1.0.1 a provider URL or token change can disconnect a saved entry from the same station. Review during the Favorites phase. |

## Phase handoff

Use the Phase 0 development source for the next phase. Preserve this checkpoint and the private backup separately. Phase 1 (Home Screen) requires user approval. Save a new source checkpoint after each approved phase.
