# NITEOWL TV v1.9.7.1 scaling test results

The reviewed scaling handoff compiled for Android TV and mobile. Both packages use com.niteowltv.player, version code 26 (v1.9.7 used 25). Android Build Tools verified both signatures, checked ZIP alignment and confirmed that each certificate matches the corresponding approved v1.9.7 APK. The SHA-256 signing certificate fingerprint is `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`.

## Automated results

| Variant | Tests passed | Failed | Skipped |
| --- | ---: | ---: | ---: |
| Android TV | 89 | 0 | 0 |
| Android mobile | 89 | 0 | 0 |

Each suite includes three targeted scaling tests. The policy test covers 70 combinations across seven layouts, expanded and restored states, and saved preferences. A missing or invalid preference selects Fit. Expanded playback and layouts other than two screens use Fit.

With a 16:9 source in a 1920 × 540 pane, Robolectric measured the Media3 aspect-ratio frame as follows.

| Setting | Video dimensions | Result |
| --- | --- | --- |
| Fit (default) | 960 × 540 | Full picture visible, with space at the sides |
| Fill | 1920 × 1080 | Crops vertically inside the pane |
| Stretch | 1920 × 540 | Fills the pane and distorts the picture |

The activity-level test opened the pane menu, selected Fill and Stretch, and checked both PlayerViews. It confirmed the same player instances and audio volumes, Fit in fullscreen, restoration of the selected mode on return, and retention of the saved preference when the activity reopened.

## Physical acceptance pending

The tests exercised the Android views and player objects on the JVM. On-device upgrade, decoded live video, provider recovery, and physical remote or touch interaction remain unverified for this build. On Shield, install over v1.9.7 and open two stacked live channels. In Video scaling, select Fit and check the full top and bottom of both pictures. Try Fill and Stretch, return to Fit, enter and exit fullscreen, then reopen MultiView. Confirm framing, audio selection, and uninterrupted playback on the other pane. Repeat the scaling and restoration checks on mobile.

## APK SHA-256

- TV: `da3906312f1101ee04e0dc26dbd52fc825d1dc4aeedab5bca73a05d782f42b70`
- Mobile: `5eee5086ff717ad7268ffbc6b20f3ed25c2f794e4e150482d583e00eca8dc5e9`
