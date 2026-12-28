# NITEOWL TV 1.9.8 • Sports Highlights
December 6, 2026. Built from the approved 1.9.7.2 development project. Both Android debug variants are ready for physical acceptance.

## Automated results

| Check | TV | Mobile |
|---|---:|---:|
| Gradle host unit and Robolectric integration tests passed | 97/97 | 97/97 |
| Failures, errors or skipped tests | 0 | 0 |
| Cached activity setup to first card bound, one host fixture run | 359 ms | 486 ms |

Each suite includes the 92 baseline tests and five Highlights tests. The host timing includes activity construction and test harness overhead. It measures card binding, not video startup or physical display latency.

- Verified publisher and video identity, editorial inclusion, matchup parsing, date grouping in America/Los_Angeles, priority and duplicate suppression.
- Mock HTTP tests exercised cache hits, ETag revalidation, HTTP 304, rate limiting with Retry-After and retaining good data on malformed refresh.
- Activity integration exercised league selection, cached card activation, opening the correct video and restoring focus to the card after returning. The viewer test checked fullscreen flags, rejection of invalid video IDs and the official watch URL fallback.
- A separate JavaScript test exercised production IFrame callback code with a controlled player, including play/pause, seek bounds, duration, position and errors 100, 101, 150 and 153. Run it with node tests/phase98/check-player.js from the source root.
- Gradle tasks assembled both debug variants and ran testTvDebugUnitTest and testMobileDebugUnitTest. No physical-device instrumentation or provider session was used.

## Live publisher metadata

The production parser processed snapshots of 11 official YouTube channel feeds. After filtering and deduplication, 55 clips had publisher thumbnails. Six grouped under Today and 49 under Recent using Pacific time. Counts are observations from this run and will change.

| Sport | Eligible entries by publisher |
|---|---|
| NFL | NFL 2, New England Patriots 3 |
| NBA / MLB / NHL | NBA 8, MLB 10, NHL 8 |
| UFC | UFC 7 |
| Boxing | Top Rank 5, Matchroom 4 |
| Soccer | MLS 4 |
| NCAA | March Madness 4, ESPN College Football 0 |

A live NHL watch URL returned publisher oEmbed metadata. The headless browser could not complete the live IFrame handshake because its network path rejected the certificate. Successful first frame, media seeking, ad behavior and regional fallback therefore require physical testing. The controlled player test does not establish actual video playback.

Feed coverage is limited to recent uploads from the listed publishers. The release uses public feeds without a paid service or bundled API key. League and publisher come from verified channel identity. Team and event labels depend on publisher wording. Missing durations stay blank until an authoritative duration is available, including from the official player during playback. The external player manages progress independently. Source and cache details are in SPORTS-HIGHLIGHTS.md.

## Installation compatibility and artifacts

Both APKs passed apksigner verification and zip alignment checks. Android package com.niteowltv.player, versionName 1.9.8 and versionCode 28 were read from each compiled manifest. The original code was 27. The signer SHA-256 of each APK matched the corresponding approved 1.9.7.2 APK.

Signer SHA-256: 9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837

| APK | File SHA-256 |
|---|---|
| NiteOwl-TV-1.9.8.apk | abb5f2cfb4c0bf7e24fd137390770a5995dc74fc8becb9aea17fd302217d372c |
| NiteOwl-Mobile-1.9.8.apk | 0739d1fa2b1f8495dbbb8f04cde817dd6f5684e0e10f972b3459ad99ad652969 |

In-place installation, real remote and touch input, subjective reference fidelity, GPU scrolling, IPTV connection counts and preservation of an actual user's data require physical acceptance.
