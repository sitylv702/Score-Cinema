# NITEOWL TV 4.1.0 • Elite Collection

## Recovery history

The original 4.0.0 and 4.1.0 temporary worktrees were unavailable. This is a fresh reconstruction. Its inputs are the archived 3.0.37 source, the 56 changed files from Signature revision `fcfa2d0742edad980cfe4881e3f30dcab44b4f2f` and the original 2172 × 724 Elite lounge artwork. Changes that existed only in the lost workspace may differ or be missing. The local recovery tags identify the reconstructed history. The development branch is `niteowl-elite-restored`. No GitHub push was made.

## Changes

- Settings → Appearance → Interface Style offers Classic, Signature and Elite. Existing Classic and Signature choices use the same preference. The old choice is honored before the default for a fresh installation. Fresh installations default to Signature. An interrupted premium startup leaves a flag to recover into Classic. Selecting a different style reopens Home in the existing application. Elite Reduced Effects limits artwork and automatic carousel movement.
- Elite Home uses a native featured area, five section cards, two panels and an eight-destination floating dock. Portrait phones use stacked panels and a horizontally scrollable dock. The header uses Pacific time. No additional player starts from the Home screen.
- Sports Center uses the shared schedule. Events are grouped by status and can be filtered by league or teams followed by the viewer. Game Day, Fight Night, PPV and live viewing use the existing routing.
- My Universe links into the selected profile, viewing progress, favorites, watchlist, history, episodes, seasons and calendar. Favorite teams and leagues are local preferences. Recommendations rely on available catalog data. Empty Home panels offer navigation while content is unavailable.
- Elite applies ice blue, graphite and platinum through the common visual helpers and separate On Demand styles. Live TV, guide, MultiView, player and settings still use the same underlying screens. No replacement playback, guide, Guardian or NEXUS engine was added.
- The app manifest explicitly suppresses the automatic WorkManager initializer in line with the library's existing initialization policy. On Demand waits for its window before opening the web surface. First-screen and profile routes use the selected interface and existing navigation.

## Build

Use JDK 17 and Android SDK platforms 35 and 36. Run the two Gradle builds in sequence. The native library outputs are inputs to the combined app. The corresponding Gradle versions here were 8.9 and 8.13.

```sh
bash gradlew :app:bundleTvReleaseAar :app:bundleMobileReleaseAar
cd unified
bash gradlew :app:assembleTvRelease :app:assembleMobileRelease :app:testTvReleaseUnitTest :app:testMobileReleaseUnitTest
```

The combined release APKs are under `unified/app/build/outputs/apk/{tv,mobile}/release/` from the project root. The original private signing material is intentionally separate. Preserve it privately to sign future updates. A new certificate will break compatibility. The signed installers are separate downloads.

## Recovery without losing app data

Use **Settings → Appearance → Interface Style** to switch back to Classic or Signature. Do not uninstall the application or clear storage to change styles. Android can refuse a downgrade from version code 410 to 400. The recovered 4.0.0 archive is for development rollback and does not contain user data. For a code rollback on a deployed installation, review data compatibility and rebuild the earlier source with a higher version code and the matching key.

Store a second copy of the installers, this project, the 4.0.0 baseline and the verification package somewhere you control. The verification package contains the test evidence, checksums and the incremental Git bundle. None of the release archives back up a user's local playlists, profiles or watch history.
