# NITEOWL TV 3.0.20 Beta

Incremental update from 3.0.19-beta (319) to 3.0.20-beta (320).

## Release notes

- Android TV uses a single full-width landscape image in a compact 34vh banner. The final TV-only stylesheet overrides the previous conflicting height and image constraints. Available normalized focal points control cropping; otherwise the image uses a top-biased crop. Titles, facts and actions remain over the artwork. Long action rows scroll horizontally and follow remote focus.
- The approved mobile banner stylesheet and shared cinematic renderer remain unchanged. The optional featured-artwork metadata argument is ignored by that mobile renderer.
- Coming Soon now has its own provider discovery and pagination, with Coming to Theaters and Most Anticipated Series sections. Movies require future U.S. theatrical release evidence; series require a new S1E1 premiere and U.S. release evidence. Trakt anticipation and TMDB popularity retain their provenance. Installed compatible upcoming catalogs can contribute independently.
- Coming Soon keeps cached titles visible, advances past candidate pages with no qualifying results, deduplicates identifiers across providers, prunes expired dates and revalidates at Pacific midnight or when the screen returns. A fresh page cannot inherit a stale-result flag from an earlier pooled-thread request.
- The calendar has a shorter skyline header, one seven-day date strip, compact icons, hidden-by-default month picker, a consolidated filter dialog and denser horizontal release listings. News and daily talk are optional; entertainment is the default. Selecting a listing opens its details.
- Calendar and catalog updates retain existing elements, focus and scroll where possible. Calendar rendering grows progressively instead of recreating the complete date range.
- Safe native reads coalesce without combining writes. Requests have independent cancellation, bounded deadlines, background pause/resume and separate execution capacity for local navigation and source selection. A canceled request and a completed request atomically claim their reply, preventing competing pause/success responses.
- Artwork queues limit concurrency and prioritize visible content. Obsolete requests and deferred observers are disposed. Search is debounced, cancels obsolete queries, shows indexed results first and continues provider pagination.
- The existing manual signed-release workflow performs targeted source and production-asset browser checks before its usual single TV/mobile build. Screenshots and logs are private Actions artifacts. Gradle caching is enabled. SDK package selection, original signing secrets and certificate verification are retained.

## Scope preserved

Package identity remains `com.niteowltv.player`. There are no changes to the Live TV library under `app/`, user database schema, credential storage, add-on installation identities, profile data, watchlists or the native playback implementation. This source preservation is not a substitute for physical regression testing.

## Validation status at delivery

Passed locally:

- JavaScript syntax for both merged flavor asset graphs, Python fixture syntax and build/sign script syntax.
- Version/package checks, the unchanged expected signing certificate, explicit Android SDK configuration and manual-only workflow trigger.
- Exact source comparison of approved mobile banner styles and the shared cinematic banner renderer.
- 20 calendar JavaScript policy/date/identity assertions, including Pacific daylight-saving cases.
- Production `ReleaseCalendar.kt` compiled and passed fixture checks for release region, entertainment classification, cache freshness, forced refresh, cancellation, reminder routing and ten existing source scenarios.
- Production `ComingSoon.kt` compiled and passed 31 backend fixture checks. These cover date and U.S. evidence, prior-release exclusions, new-series verification, streaming schedule parsing, caches, expiry, pagination, independent add-ons, IMDb resolution and inherited stale state.
- Coming Soon JavaScript model checks for qualification, expiry, identity merging, immutable cached data and ranking/cursors.
- Bridge request tests for both flavors: read coalescing, write isolation, independent subscriber cancellation, deadlines, background resume/defer and route ownership. A 24,000-row fixture checks alias deduplication without catalog truncation.
- Compiled production Engine request/cache methods tested for request isolation, cleanup, concurrent cache coalescing, interrupted waiters, stale retry cooldown and forced recovery.

Not verified locally:

- Rendered browser screenshots, pixel comparison and browser interaction checks. Chromium could not open required local sockets in the execution environment; the automatic approval policy rejected the requested sandbox exception. No browser pass is claimed. Those checks are included in the existing release workflow.
- Full Android APK compilation, signing verification against produced APKs, installation, real provider responses, source playback and physical NVIDIA Shield/mobile behavior. The GitHub workflow and device testing perform these stages.
- Device performance targets. No under-200ms startup, under-30ms remote response, 60 FPS or sustained-memory result is claimed. Fixture execution times are not device benchmarks.

The backend tests compile production logic with fixture application services; they do not constitute a complete Android build or live-provider integration test.

## Data coverage and release-date limits

An enabled TMDB configuration supplies verified theatrical discovery. Series candidates use the existing configured providers and TVmaze verification. A globally labeled streaming channel alone does not prove a U.S. premiere; such results are omitted without suitable evidence. Provider timeouts, unsupported catalogs and unavailable regional data are distinct from a valid empty result. No complete official streaming catalog or guaranteed future release date is asserted.

## GitHub checks

The existing `banner-release.yml` workflow remains manually dispatched. It uses the commit's parent as the v3.0.19 mobile rendering baseline, so apply the supplied patch as one incremental commit. The provided updater does this and tags the prior source before applying it.

UI tests use local deterministic bridge fixtures. Banner checks render synthetic subject markers and, when the external image hosts permit retrieval, two public photographic examples. Those photographs are temporary test inputs and are not included in the source patch or APK. If unavailable, the log records that limitation. A UI failure stops compilation and leaves a private `NiteOwl-3.0.20-ui-checks` artifact for diagnosis.

The signed APK artifact is `NiteOwl-3.0.20-signed`; automatic public APK publishing is not enabled. Repository signing secrets are consumed only by the existing signing step and are never copied into this patch.

## Physical approval checklist

1. Install the matching TV/mobile APK over 3.0.19 without uninstalling. Confirm version 3.0.20, add-ons, provider settings, profiles, Favorites, Watchlist and progress remain present.
2. On Shield, inspect Home, Movies, TV Shows, details, services, networks and New Releases. Banners should be about one-third of the screen, span the full width and show one continuous image. Review several backdrops with faces near the left, center and right. Check every action by D-pad, including horizontally overflowing actions.
3. Confirm a complete first poster row is visible below Home/catalog banners at the usual TV display setting. Scroll down and return to the banner. Check text remains readable and important artwork is reasonably visible.
4. On mobile, compare approved banner appearance in portrait and landscape and check touch controls.
5. Check Coming Soon with configured providers: upcoming U.S. theatrical movies, brand-new series, correct dates, no returning seasons or expired titles, automatic paging, View All, trailers, Watchlist and reminders. Check manual refresh and an offline cached visit. Unknown regional evidence should not be represented as confirmed.
6. Check the calendar's seven dates, Today, previous/next, hidden month picker, Agenda/Month and consolidated filters. News/daily talk should be absent by default and available when enabled. Confirm distinct episodes remain separate and release listings open the correct details.
7. Scroll long catalogs/calendar lists, enter Details, return, then use More Like This. Confirm focus/scroll restoration and the approved far-right View All return-to-top behavior. Verify no gold focus remains on unrelated controls.
8. Enter and replace search text rapidly. Ensure old-query results cannot replace new results, and additional catalog pages remain reachable.
9. Start playback, choose another source where needed, resume, change subtitles/audio, exit and return. Check browsing work does not interrupt playback. Repeat Live TV, Sports, TV Guide and MultiView smoke checks.
10. After an extended browsing/playback session, verify no progressive slowdown or memory-related restart. Record actual cold/cached navigation timings on the Shield separately from the stated targets.

Physical approval remains pending. Do not treat a successful build or fixture check as device approval.
