# Phase 9.7 build handoff
Approved baseline: 1.9.6.1 Fight Night (user approval). Candidate: 1.9.7, versionCode 25. Continue this archive, not an older source. Do not repeat prior recovery or research.

## First action
Use existing Android SDK 35 / build tools 35.0.0, JDK 17, Gradle wrapper 8.9 and original private signing key. Run `scripts/build-phase97.sh` with the original keystore path, alias, passwords supplied securely as environment variables and approved APK path. Never print or package credentials. The script builds both flavors, runs unit suites, compiles instrumentation APKs, signs and checks package/version/certificate. It has passed shell syntax checking only, not Android execution. Fix only actual build/test failures and save changes incrementally. If the approved APK certificate differs from the recorded fingerprint, stop and reconcile; never silently change signer. No new signing key or uninstall.

## Targeted acceptance
- Upgrade over approved 1.9.6.1; retain provider, favorites, settings, layouts, reminders.
- Local Channels: ZIP 89108, first open and repeat, restart, EPG refresh, clear cache; measure cold/warm category display separately from video startup. Check lineup changes invalidate index and Las Vegas remains first. Report actual results; no invented timing.
- Game Day: cached schedule appears before network, refresh scores and broadcast matches without blocking or resetting playback. Right from listing visits Fullscreen and Info before dates (existing intermediate controls remain reachable); reverse focus and preserve selection.
- Guide: left boundary to channel column then category handle, reverse; long-press Down reaches footer, normal Down scrolls, verify every existing footer action, portrait and landscape, Back restores selection. Gold only on focus.
- Clear Cache: verify expired files and memory logos removed, current guide, subscriptions, local index, favorites, recordings and active playback retained. In-flight requests may repopulate logos.
- MultiView: stacked 2-pane full display centered crop, all seven layouts, up to 12 only if supported, actual decoder/provider errors, independent bounded retries and no duplicate reservations. 60-minute Shield soak and individual stream interruption where possible.
- Regression: Live TV, Sports, Fight Night filters and broadcasts, reminders, Quick Switch highlight then Back leaves current stream unchanged, OK commits, EPG refresh, favorites, mobile touch.

Run both TV/mobile instrumentation suites where emulator permits. Distinguish emulator from real Shield/provider testing. Deliver signed TV/mobile APKs, final source ZIP, checkpoint, test report, measured performance and limitations. Stop for user approval before 9.8. Standalone Kotlin checks passed; Android compilation and runtime tests remain unexecuted in the current environment.

## Additional pre-build review
All six XML files parsed, local Kotlin R references resolved (including item type IDs), and both bundled JARs passed ZIP integrity checks. GitHub CI artifacts now exclude instrumentation APKs and are explicitly labeled not for upgrade; mobile instrumentation is scheduled after successful TV instrumentation. CI has not been executed. Use the original-signing build script for delivery, not CI debug APKs.
