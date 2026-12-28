# NITEOWL TV 4.1.1 · Elite Sports Center Pro

This update continues the verified 4.1.0 Elite Collection source at commit
`9db2f34a28c5b9d0372b68ea8475be05594b5514`. The original recovery notes in
RECOVERY-4.1.0.md describe that baseline. Version code 411 uses the existing
`com.niteowltv.player` package. The release filenames retain Elite Collection
for compatibility with the previous download naming convention.

## Changelog

### Sports Center

- Open **Sports Center** from Elite Home to start in All Sports. The fixed tabs are All Sports, Game Day, Command Center and Fight Night & PPV. Day and league filters remain accessible above the event list. Game Day includes date shortcuts and opens the established full Game Day view. Fight Night retains the full event browser.
- The new list groups live, upcoming and completed listings by league. Event rows show available team marks, provider status, scores, times and network details. The existing calendar uses Las Vegas time. Followed games move up within their groups. Expired live confirmations are checked again before requesting a stream.
- Director menu entries on the other interfaces open the same integrated Command Center. Nested details and preference dialogs still use their existing native screens. The selected league drives today's scoreboard, ranked broadcasts, cached standings and the team directory. Ranked MultiView uses the existing capacity, coverage and connection checks. Selecting a tab never requests playback.
- Alert settings and Guardian Pro 3.0 Activity Center remain in the shared player. Closing the dashboard returns to the previous view.

### Favorite teams and leagues

- Pick a sport and a league, search by name or abbreviation, then select or clear teams. My Favorites filters the current league. The count covers all selections. The directory is requested independently of the day's matchups. Available league pages are merged, deduplicated and sorted. The app stores successful directory and standings responses in its cache and can display the last successful response during refresh.
- New selections use the active viewer when available. Previously shared Director selections remain shared. Older name-only Elite selections retain their previous name matching and can be removed in Command Center. Selecting a team explicitly does not select a favorite league. Save favorite leagues separately to add shortcuts on Elite Home.

### Elite Home and mobile

- The sports panel has Following, All Leagues and saved league shortcuts. Select the panel title to open Sports Center. Selecting an available live game takes the established playback route. Selecting an upcoming game opens matchup information. Today opens the date picker.
- Both panels use independent horizontal RecyclerViews with recycled cards. Thumb length and position use the actual scroll extent, range and offset. A rail that fits on screen does not display a thumb. Viewer, league and leading-card anchors are tracked independently during navigation.
- Continue Watching uses the active profile's encrypted progress index. The earlier eight-item display cap and first-32-record read cap are removed for Elite. History rows show the available artwork, episode, percentage and remaining time. The normal On Demand route rechecks the viewer before opening the saved episode with autoplay. Ambiguous episode identity, unavailable streams, PIN protection or profile selection can require an extra step. Finished items with a next episode follow the existing library rules.
- The mobile dock reserves navigation and gesture space and sizes visible buttons to its available width. The dock scrolls horizontally. The two panels remain in the vertical Home scroller, above the dock.
- Classic and Signature Home layouts and the existing artwork are unchanged. No new playback engine, network service, database or Home NEXUS session was introduced.

## Upgrade and recovery

Install only the correct APK for the device over a compatible installation. Both variants share a package ID. The Android installer must accept the signing key and version. If the upgrade is refused, retain the old installation and its data. Do not clear data or uninstall to force an upgrade.

To switch styles, choose **Settings → Appearance → Interface Style**. For a source rollback, restore `recovered-4.1.0-elite` in the local Git history or extract the saved 4.1.0 source ZIP. An older APK can be rejected as a downgrade. A production code rollback needs a compatible higher version code and the original signing key. User accounts and credentials are not included in the source archive.

## Build

Use JDK 17, Android SDK platforms 35 and 36, and the two existing Gradle wrappers. Build the native library variants before assembling the combined app.

```sh
bash gradlew :app:bundleTvReleaseAar :app:bundleMobileReleaseAar
cd unified
bash gradlew :app:assembleTvRelease :app:assembleMobileRelease :app:testTvReleaseUnitTest :app:testMobileReleaseUnitTest
```

The native tests run from the project root. The verification archive records the selected suites, package checks and limitations. The release signing script validates the historical certificate before exporting the APKs. Keep the private keystore and its environment variables outside the source tree.
