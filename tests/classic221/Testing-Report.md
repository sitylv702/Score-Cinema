# Classic restoration testing

| Evidence | Result |
|---|---|
| TV release-flavor automated tests | 128 passed |
| Mobile release-flavor automated tests | 128 passed |
| Signature and identity | Original certificate, production manifests, package name and version code verified on both APKs |
| Installed build assets | Both APKs checked for Elite resources, screen classes and the startup selector; original Classic main resources compared byte-for-byte with approved Classic 2.0.2 |
| Emulator | Mobile upgrade on a running emulator remains unverified. TV upgrade on a running emulator remains unverified. Android 9 booted and ADB transferred both mobile APKs. Its package manager failed to complete the baseline installation within 180 seconds, before it could run the update or start the candidate. |
| Physical devices | Pending owner testing on NVIDIA Shield and Android mobile |

The host suite uses JUnit, Robolectric and local network fixtures. Coverage includes direct Classic Home from saved Elite task state, selective preference migration, View All and video selection, Classic focus styling, default guide/category ordering across refresh and recreation, large local playlists, EPG failure and retained cache, Fight Night data/artwork, pregame streaming, Favorites toggling with the same player, automatic external Highlights handoff, MultiView origin return, cycling, independent replacement and recovery. Per-case manifests are included under tests/classic221.

**Storage review.** The v2.2.0 recording entity, DAO, database name and schema version 1 are unchanged. Encrypted subscription vault implementation and key alias, stable Favorites identities and order, ZIP index, EPG cache and reminders match the later installation. Layout migration removes only the obsolete interface-layout preference on Home entry. Existing histories and saved layouts continue using Classic's player preferences. Older archives were never installed onto a user's device. Automated fixture checks and package identity verification do not certify a customer's actual saved data.

**Physical acceptance.** Install over 2.2.0. Confirm direct Home on first launch and restart, retained playlists/credentials, saved ZIP, guide, Favorite order, history, reminders and layouts. On Shield test held-D-pad scrolling, active-only focus and all seven MultiView sizes as supported by provider and hardware. Tune a verified pregame channel, change one stream, switch audio, cycle fullscreen, interrupt one stream and check origin on Back. Open a Highlights grid, play a restricted video, then return from YouTube. On mobile rotate Home, Guide, playback and Highlights; try the Home menu, Quick Switch and touch cycling. Real provider access, long-duration streaming, decoder load and final visual acceptance require physical testing.
