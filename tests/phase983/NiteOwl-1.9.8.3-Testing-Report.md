# NITEOWL TV 1.9.8.3 • MultiView and Fight Night

Built from the complete approved 1.9.8.2 source ZIP. Both debug APKs have package com.niteowltv.player and version code 31. Android signature verification and zip alignment passed. Both signing certificate SHA-256 values match the previous release: 9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837.

## Automated regression

TV: 105 passed. Mobile: 105 passed. Zero failures, errors or skipped tests. The controlled Highlights JavaScript player test also passed.

- Exercised circular navigation in all seven layouts with empty, out-of-range and single assigned slots. The activity test used two existing ExoPlayer instances and checked D-pad handling, changes in audio volume, fullscreen and Back-to-grid focus. Separate replacement coverage checked both player identities, preserved assignments and audio on the other window.
- Checked all four occupied-screen menu options, separate scaling control and Fit/Fill/Stretch behavior, plus existing layout, swap, recovery, reservation and Quick Switch tests.
- Checked the common Game Day opponent matcher, active provider listings, alternative regional stations, duplicate streams, unrelated programs and expired listings on fixtures. Combat uses the existing Fight Night segment matcher. Evidence comes from subscribed stations, current listings and event identifiers. A network name alone cannot verify a broadcast.
- Checked the native Game Day label and focused/unfocused border states. Pixel-level appearance on hardware remains for acceptance.
- Checked calendar line unfolding, dates without start times, cancellation/completion exclusion and cross-source deduplication. Existing Highlights routing and focus-return tests passed for both builds.

## Boxing sources and coverage

A live metadata check on December 6, 2026 ran the production parsers against the two official event listings and their detail pages. Matchroom yielded six cards and 33 published bouts. Queensberry yielded three cards and three listed bouts. All nine promoter entries had artwork. Some were the same event on both sites.

The additional Boxing Schedule personal calendar supplied four eligible upcoming cards in that snapshot. Three overlapped the promoter listings. The combined dashboard input had nine distinct upcoming cards, up from eight. Results are a snapshot, not a promised future event count. The calendar adds announced matchups including non-PPV cards, without a popularity or pay-per-view threshold. It supplies no fighter portraits or undercards in the tested feed. Promoter entries take precedence. Dates without a published time display Time TBA; the calendar never establishes live status or an IPTV entitlement.

| Source | Use in this build |
|---|---|
| Matchroom Boxing | Existing official cards, venues, artwork and undercards. https://www.matchroomboxing.com/events/ |
| Queensberry Promotions | Updated the existing integration to its current official events URL. https://queensberry.co.uk/pages/events |
| Boxing Schedule | Each device reads a public calendar for personal fight-night planning. No central rehosting, bundled calendar data, key or paid API. Metadata refresh interval is 15 minutes, with the existing short-term offline cache. https://www.boxingschedule.info/boxing-calendar and https://www.boxingschedule.info/terms |
| FightNights | API use requires written permission. No automatic import. https://fightnights.com/terms |
| BoxingScene | Automated collection requires prior written authorization. No automatic import. https://www.boxingscene.com/boxingscene-terms |
| BoxRec | No licensed feed was supplied or verified for this release. No automatic import or account access. https://boxrec.com/en/policies/terms_conditions/public |

## Physical verification

No physical Shield, phone or authorized live IPTV session was used for this build. Real decoder continuity, uninterrupted provider playback during substitution, actual international feed coverage, device focus rendering and an in-place upgrade with user data require the included physical checklist. Alternative feeds are available only when event evidence and the user's lineup support them. Neither a complete international schedule nor complete undercards are guaranteed.

NiteOwl-Mobile-1.9.8.3.apk SHA-256: 6c0acd8b5704534d2eef32ac2acf632bbc8f9bb6b65e98e0df330c611051d86a

NiteOwl-TV-1.9.8.3.apk SHA-256: f1090025d6d4edc69c59b675b1899ea4613e6c5d14d69b589ad2decf7f582b45

