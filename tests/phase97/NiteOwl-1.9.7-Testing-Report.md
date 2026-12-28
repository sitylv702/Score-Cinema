# NITEOWL TV v1.9.7 testing report

Built from the attached reviewed Phase 9.7 source handoff. Both Android variants use package `com.niteowltv.player`, version name `1.9.7` and version code **25**. The release includes the reviewed changes to Local Channels, Game Day, Guide navigation, cache cleanup and immersive MultiView.

## Build and signature

Gradle 8.9, JDK 17, Android SDK 35 and Build Tools 35.0.0 produced both application APKs and both instrumentation APKs. Android's apksigner verified both deliverables and the approved v1.9.6.1 TV APK. All three share SHA-256 certificate fingerprint `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`. The approved APK is version code 24. Both new APKs passed zipalign checks.

## Automated results

| Variant | Unit and Robolectric tests | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Tv | 86 | 0 | 0 | 0 |
| Mobile | 86 | 0 | 0 | 0 |

The same suite ran against both flavors. The local-market regression checks a 20,009-channel lineup, ZIP 89108 priority, retained disk index and equivalent results after reconstructing the lineup. The Game Day test reopens a cached schedule in a fresh store whose network function throws if called. An empty verified schedule remained available without a network request.

### Host measurements

| Fixture operation | TV flavor | Mobile flavor |
| --- | ---: | ---: |
| Initial Local Channels classification | 184.98 ms | 213.29 ms |
| Same lineup and market in memory | 0.017 ms | 0.024 ms |
| Equivalent reconstructed lineup, persisted index available | 22.55 ms | 38.18 ms |
| Game Day disk read, cached empty schedule | 3.79 ms | 4.22 ms |
| Game Day repeat read | 1.42 ms | 1.46 ms |

Single observed host test runs. The first local timing excludes initial ZIP directory lookup. The Game Day timings measure metadata access with an empty schedule. These measurements exclude screen rendering, video startup and network time. Shield performance requires physical testing.

## Android runtime and limitations

Both Android instrumentation test APKs compiled. The API 28 software emulator reported boot completion. ADB timed out installing the approved APK in two attempts and also timed out on a direct installation of the new TV APK. The instrumentation runner therefore did not execute either suite. The timeouts provided no Android package-rejection or signature-mismatch message. Package and signing compatibility were verified from the artifacts. In-place upgrade and user-data retention still require device confirmation.

No physical NVIDIA Shield or mobile test was performed. Live subscription playback, hardware decoder limits, on-device navigation and the 60-minute MultiView soak remain open for physical acceptance.


## Physical acceptance

- Install the TV update over v1.9.6.1 on Shield and confirm playlists, provider settings, Favorites, ZIP, layouts and reminders survive. Repeat with the mobile build on the phone.
- Open Local Channels with ZIP 89108, return, restart, refresh EPG and clear expired cache. Check Las Vegas ordering, first display and repeat display times. Confirm lineup changes invalidate the local index.
- Navigate Game Day from a listing through Fullscreen and Info to the dates and back. Verify live schedule and score refresh leave playback and selection intact.
- In TV Guide check Left from programs to channel column and category selector, normal Down scrolling, long-press Down to footer, footer actions and return from playback. Repeat in mobile portrait and landscape.
- Exercise MultiView layouts 2, 3, 4, 6, 8, 9 and 12 within subscription and decoder capacity. Check the stacked two-window crop, focus, audio switching and Quick Switch. Run at least 60 minutes and interrupt one stream to confirm independent recovery.
- Check Fight Night filters, broadcast selection and reminders with a live subscription. In Quick Switch highlight a second channel, press Back, then repeat and confirm with OK.

## APK SHA-256

- NiteOwl-Mobile-1.9.7-debug.apk  `3d9692af2d44f0be2cfa3e7527cc8c2b761d72e63fa9c836f570868e51a9cf27`
- NiteOwl-TV-1.9.7-debug.apk  `c522ee962c474a281163c9558d3956ec51458d46d4216e49a2074318e670b3b9`
