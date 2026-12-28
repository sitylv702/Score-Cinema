# Classic 2.0.0 production testing
Baseline: approved v1.9.9.1 complete development ZIP, SHA-256 `022383380097e8e422409812b650c6552ae9cb81c9c050f789deecace0306c64`. This run used the native TV and mobile release variants. No live customer account or private signing material is in the test records.

| Check | Result |
|---|---|
| Build | Both release variants assembled with Gradle 8.9, Java 17 and Android Build Tools 35.0.0. Android release vital lint finished for both. The missing lint tool was fetched for the initial build; final release tasks completed with the pinned dependency corrections. |
| Package, signatory, alignment | Both report com.niteowltv.player / 2.0.0 / code 34 (previous code 33). Final APK signatures verified with schemes v2 and v3. Each certificate matches its approved 1.9.9.1 counterpart. zipalign passed with 16 KiB native alignment requested. arm64 and x86_64 native ELF LOAD segments inspected at 0x4000 alignment. Runtime on a 16 KiB device is unverified. |
| Release-only behavior | Final binary manifests omit debuggable, testOnly, instrumentation and WorkManager's development diagnostics receiver. Final DEX scans found none of the three developer log markers checked and no JUnit, Robolectric or MockWebServer markers checked. Application recovery diagnostics remain. |
| Tests | 114/114 TV and 114/114 mobile release-variant JVM/Robolectric cases passed, zero failures, errors or skips. The same suite was run independently for each build. Case-level results are in tests/classic20/test-results.csv. |
| Dependency review | 59 resolved runtime artifacts per variant including bundled jsoup. Versions and SHA-256 in tests/classic20. Test tooling is scoped to test builds. |
| Upgrades and user data | Matching package, signatory and increasing version code. Source comparison confirmed no change to credential storage, database, favorites, reminders, playlists, settings or playback state persistence. |

## Feature coverage
- Dashboard launch and card destinations, focus restoration, channel identity after refresh, recents, Favorites reordering, Live TV, Sports filters and 21,000-channel lineup caching.
- Game Day score/status logic, pregame verification and fullscreen continuity; Fight Night card/status handling, boxing discovery, artwork identity, disk cache and limits of broadcast matching.
- With the updated parser, the saved 1.9.9.1 real-source boxing snapshots produced identical output: 38 visible events, the Haney–Paro matchup and both named portrait URLs. This is a fixture comparison, not a new live-source verification.
- Sports Highlights discovery, restricted embedding, single external launch and dashboard return logic; MultiView 2–12 layouts, independent window replacement/recovery, looping fullscreen navigation, audio selection and stacked Fit/Fill/Stretch.
- Guide time offsets and Pacific boundaries, ZIP 89108 local priority, EPG refresh, failure retention, Clear Cache preservation and APK signature/package/version checks. Automated tests exercise controlled inputs. They do not establish uptime of live feeds, decoder throughput, or restrictions imposed by a real provider.

## Runtime evidence
The API 28 software emulator booted. The first ADB run timed out during baseline installation and the second timed out during guest setup. Neither supplied a verified 1.9.9.1 → 2.0.0 install result or on-device startup result. The signed APK manifests, certificate comparisons and host Activity startup tests passed independently. Physical upgrade and retention of actual saved data remain open.

Controlled Robolectric benchmark, seven warm repetitions per build:

- Tv: 11.5 ms median dashboard Activity creation on the host; 1 playlist request across warm repeats.
- Mobile: 10.8 ms median dashboard Activity creation on the host; 1 playlist request across warm repeats.

These timings exclude Android process creation, network streaming and hardware decoding. No physical Shield, mobile, sustained playback, thermal, actual notification or customer-data run was performed for 2.0.0. The preceding 1.9.9.1 physical approval was supplied by the owner. Use the physical checklist for current release acceptance.

## Artifact verification
Certificate SHA-256: `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`. This is the original development signer. See the commercial readiness report before public distribution.

- NiteOwl-Mobile-2.0.0.apk: `2a3a6f74f8ee7cd4e0c0905dae8a30e32539041684ec8f1e0f1f51331aea7bf9`
- NiteOwl-TV-2.0.0.apk: `449f53c1361c0416165faa8e07ff8ff30b04c7e4f35a3ff25274d343e4cef68d`
