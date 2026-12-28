# NITEOWL TV v1.9.9.1 · Boxing coverage and fighter artwork

## Build and upgrade

Built the Android TV and mobile variants from the complete physically approved 1.9.9 project. Both APKs have package `com.niteowltv.player`, version name 1.9.9.1 and version code 33, previously 32. Android Build Tools verified each final APK signature, byte alignment, package and installed-version metadata. Each signing certificate matched its corresponding approved 1.9.9 APK. Certificate SHA-256: `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`.

## Results

| Verification | Result |
|---|---|
| Android TV JVM and Robolectric suite | 114 passed, 0 failed, 0 skipped |
| Android mobile JVM and Robolectric suite | 114 passed, 0 failed, 0 skipped |
| Actual calendar and schedule snapshots | The production parsers found the named Haney–Paro card on December 19 at 5 p.m. Pacific with an empty IPTV lineup. |
| Real fighter photos | Both exact-name main-event fighter records resolved to different official images. Downloaded Haney's 199 × 350 PNG and Paro's 333 × 500 PNG. Image files are retrieved at runtime; the downloads package contains no republished test photos. |
| Android hardware, real IPTV playback and installation over user data | Pending physical approval. No physical run was performed for this build. |

## Targeted verification

- A dated event more than 90 days out remained available with no provider or guide entries. A publisher announcement alone supplied no playable channel. A matching current pre-fight EPG entry did; a network name by itself did not. The app formats the event from the source instant in Pacific time.
- Verified nested reminder descriptions cannot overwrite event descriptions; duplicate events merge broadcast evidence, final/cancelled entries leave the visible list, and an officially sanctioned undercard already included in a full event card does not get a separate event tile.
- The initial regression run caught cancelled records with unrelated IDs hiding a valid existing UFC fixture. Suppression was narrowed to the same record or corroborated, source-backed matchup. The original regression passed in the final TV and mobile runs.
- Image checks covered a mismatched name, an unrelated occupation and incomplete license metadata. In the controlled Android image-cache test a successful fetch made one request, a new loader used the disk cache without another request, and two failed refresh attempts retained the old image. A missing image exhausted its two attempts, and redisplay during backoff issued zero further requests.
- Existing tests exercised Fight Night, calendar deduplication, limited and unavailable schedules, reminders, Game Day, pregame access, regional broadcast matching, Live TV, TV Guide, Favorites, Quick Switch, Sports Highlights handoff and the supported MultiView layouts, cycling and recovery. Per-case results are in tests/phase991/automated-results.csv.
- No account data migration, new permissions, paid service, player replacement or visual layout redesign was introduced.

## Source and photo sample

Downloaded on December 6, 2026. These are point-in-time observations. The combined count below covers only the named sources in the sample and excludes the other existing feeds.

- Chronicle 22; second calendar page 6; WBA 19; combined visible 38
- Haney–Paro: DAZN; listed bouts 2; empty IPTV lineup yields 0 alternatives
- PORTRAIT Devin Haney https://www.matchroomboxing.com/app/uploads/2023/09/haney.png
- PORTRAIT Liam Paro https://www.matchroomboxing.com/app/uploads/2021/12/Paro-cutout.png

Matchroom official event-page samples, covering main events and smaller undercard bouts:

- diaz-vs-chaves.html: 10 bouts; 2 named portrait URLs; 18 empty or theme fallback.
- monte-carlo-showdown-vii.html: 5 bouts; 6 named portrait URLs; 4 empty or theme fallback.
- fury-vs-joshua.html: 12 bouts; 4 named portrait URLs; 20 empty or theme fallback.

The online coverage test verified individual feed responses and ran the Android project's parsers on those bytes. It did not measure real device presentation, frame rate, or completion of a 91-day online pagination sweep. The calendar publishes only announced events; the tested Chronicle feed's latest listing was February 27, 2027. Future-dated test fixtures verified the app accepts dates beyond 90 days. The available secondary event detail returned two Haney–Paro bouts, fewer than Top Rank's announced undercard. This release does not fill unpublished or unlicensed rows by guessing.

If official photography, a licensed exact-name alternative or a reachable image host is unavailable, users see the original owl branding with matchup and schedule text. Some official fighter records lack undercard portraits. A decoder, provider, remote focus, layout, real notification or user-data sign-off requires the physical checklist.

## SHA-256 hashes

- NiteOwl-Mobile-1.9.9.1.apk — `c4842c3f26c1ff0c881a3138db67a111f213cc936723f2458efff2f7fcbaf0e2`
- NiteOwl-TV-1.9.9.1.apk — `ad0ac8a4091064214bddd6b10c0708a51f85e999bf70f895663b08c32ac8614a`
