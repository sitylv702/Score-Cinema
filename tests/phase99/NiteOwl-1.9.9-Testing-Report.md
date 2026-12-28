# NITEOWL TV v1.9.9 final stabilization report

## Release and build

The baseline was the approved complete 1.9.8.3 development ZIP. Android TV and mobile debug-flavor APKs and both instrumentation test APKs compiled. Package `com.niteowltv.player` and version code 32 (previously 31) were verified from each final manifest. Android Build Tools verified APK signing and ZIP alignment for both variants. Each signer certificate matched its respective approved 1.9.8.3 APK. SHA-256 certificate fingerprint: `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`.

## Corrections

- Game Day skips stations with no guide information before sports classification. Guide-derived events reuse Pacific calendar day boundaries and sport patterns. MultiView alternate broadcast matching verifies the selected channel first and examines current listings; overlapping listings are retained. Team and program evidence still determine which alternate channels qualify.
- Fight Night reconciles reminders against the full feed off the UI thread and avoids reconciling the displayed subset a second time. Game Day polling resumes only when returning to Game Day.
- Low-memory callbacks on the shared Activity base and the Highlights dashboard release the bounded decoded-image cache. Image fetches keep their existing size and parallelism limits. Single-player and MultiView player lifecycle, retry budgets, decoder limits, audio behavior and buffer tuning were reviewed and retained.
- Recording history now retains only known application error messages and replaces unsolicited exception text with a generic reason. Settings displays a provider hostname without the URL's login, path or query. Each selected APK is staged to a unique app-private cache file. An incomplete copy is discarded; older temporary files are pruned on subsequent selection. The updater checks package, nonempty matching signers and increasing version code. After returning from Android's install-source permission screen the candidate goes through validation and user confirmation again.
- Build number and tests are updated. The production resource layouts, branding, database schema, user preferences format and manifests match the baseline. There is no installation-time data conversion.

## Automated verification

| Variant | JVM and Robolectric cases | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| TV | 109 | 0 | 0 | 0 |
| Mobile | 109 | 0 | 0 | 0 |

The source ZIP includes the per-case results in tests/phase99/automated-results.csv. The builds share code; these are executions per variant. Separate controlled JavaScript playback tests passed for play/pause, seek, progress and publisher restriction callbacks. Both Android instrumentation suites were compiled. Device execution status is recorded below.

| Area | Verified in controlled tests or source review |
|---|---|
| Home, Live TV, Sports, navigation | Dashboard destinations, provider playlist and category parsing, mixed PPV filtering, deep list positions, Back from fullscreen, focused Game Day row, Quick Switch selection and swipe gesture. |
| Game Day and Fight Night | Scheduled pregame preview made a media request to a local server; live transition used the existing player. Tested schedule-cache failure handling, alternative regional feeds, time boundaries, results and duplicate boxing entries, event status and reminder offsets. Live publisher coverage was not remeasured. |
| Guide, local, Favorites | 20,009-station local market fixture including 89108; local stations without EPG, guide drawer, time zones, overlapping listings on Pacific fall-back day, no-data gaps, duplicate refresh coalescing, cache preservation on error, favorite identity/order after provider edits. |
| MultiView | 2/3/4/6/8/9/12 geometry, occupancy, wrapping fullscreen cycling, independent replacement, audio ownership, scaling modes, saved layout restoration, reservation reuse/drop, independent stall/retry budget and thermal pause logic. CPU-side matching reused the same guide data for before/after checks. |
| Highlights | Cached metadata and failure backoff, exact video identity, focus/position restoration, publisher-blocked handoff, duplicate suppression, official handler preference, hidden embedded-player error output with a controlled player. |
| Security, resources and storage | Verified update policy and redacted hostname in new cases. Reviewed platform Keystore credential storage, non-exported update file provider, permission requests, playback diagnostics, scheduled-work cancellation and cache cleanup paths. App-managed cloud backup is disabled in the manifest. Existing HTTP support remains for providers using cleartext URLs; those connections lack transport encryption. The source packaging excludes keystores and build caches. |

## Device verification and limitations

Software emulator attempt: API 28 software emulator booted
ADB install failed or timed out for tv.

The performance report distinguishes JVM work, Android host-side UI binding and the first local HLS segment request. Physical Shield/mobile testing, actual retail YouTube app transitions, pixel-level alignment, end-to-end subscriber playback, expired-account responses, in-place data retention, long-running leak and thermal measurements, and the 60-minute MultiView soak remain pending. OS memory eviction and real decoder/provider limits were not certified by these tests. Full manual cache clear and installer confirmation also require device validation. Existing approved physical results belong to the previous version.

## APK integrity

- NiteOwl-Mobile-1.9.9.apk SHA-256 `2d007be0162a5aa5b26aa12af7b501ef4cdc7c14debd69c95f27760b9899380c`
- NiteOwl-TV-1.9.9.apk SHA-256 `f9528112cfb47f7250401489350b0efc877c24609b95fc74d0bcbba1fe99aae5`
