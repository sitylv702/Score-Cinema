# NITEOWL On Demand 1.1.0 physical acceptance

Record device model, Android version, TV/display, network, date and result. Run the TV column on NVIDIA Shield and the mobile column on Galaxy S25 Ultra. Use your authorized accounts and playback sources. Keep keys, manifest URLs, tokens and pairing codes out of screenshots and bug reports.

| Check | Shield | S25 Ultra |
|---|---|---|
| Install the matching 1.1.0 APK as an update to the signed beta. Confirm the existing add-ons, Favorites, watched state, resume time and preferred language. | ☐ | ☐ |
| Launch NITEOWL On Demand and NITEOWL Live TV separately. Check package identity in Android Settings. | ☐ | ☐ |
| Browse Home, Movies, TV Shows, Search and My List. Check gold focus movement, Back restoration, scrolling and artwork. On the phone rotate between portrait and landscape and check system-bar spacing. | ☐ | ☐ |
| Open all nine streaming services. In TV Networks check VH1, A&E, History and National Geographic episode coverage against shows you follow. Distinguish network credits, current subscriptions, rentals and purchases. | ☐ | ☐ |
| Open Top 10 → Netflix. Compare both weekly charts with Netflix Tudum for the displayed US reporting week. Check the movie title, edition, position, poster and Netflix button. | ☐ | ☐ |
| Keep Trakt disconnected. Favorite a title, save a different title to Watchlist, follow a series, mark an episode watched, then play, exit, restart and resume. Test Remove from Continue Watching. | ☐ | ☐ |
| Check recommended genres and Because You Watched after creating local history. Reorder or hide a Home row. Check Episode Calendar against published release dates. Opt in to notifications only if wanted. | ☐ | ☐ |
| In Settings connect your own authorized Trakt account via QR and the official activation code. Sync Now and compare watchlist, history, watched episodes, playback progress and lists. Disconnect and verify local history remains. Repeat with a second test account and check account isolation. | ☐ | ☐ |
| Install two differently configured AIOMetadata and two AIOStreams instances. Independently rename, reorder, disable, refresh, replace one and remove one. Confirm another instance still works. | ☐ | ☐ |
| In Settings scan the TV pairing QR from a phone on the same Wi-Fi. Compare the certificate fingerprint, submit a credential, cancel and verify it is absent. Repeat and approve. Try expired QR and manual entry. | ☐ | ☐ |
| Supply only provider credentials you are authorized to use. Test the connection, priority, discovery and disabling for each available service. Try an incorrect key and a disconnected network. | ☐ | ☐ |
| Play an authorized film and an episode. Test OK or touch to reveal, 10-second skips, seeking, pause, resume, original aspect, captions, audio language, speed, start over, source changes, hardware media keys and Back with controls shown and hidden. | ☐ | ☐ |
| Verify hiding at 3, 5 and 10 seconds while playing. Pause or open a menu and verify it stays visible. Check one real HDR/Dolby source on compatible hardware. Check markers only on a file containing authored markers. | ☐ | ☐ |
| Play a series episode through its end. Test next-episode countdown, cancellation, episode picker and saved season when returning to details. Interrupt a source briefly, then change source; compare resume positions. | ☐ | ☐ |
| Search installed catalogs beyond page one. Clear cache and confirm private settings, add-ons, favorites and progress survive. Perform a manual refresh and a missed-midnight refresh in Pacific time. | ☐ | ☐ |
| Measure cached screen opening, focus movement, first video frame and buffering on your network. Log media type, resolution and player action. Capture screenshot after five seconds for immersive playback. | ☐ | ☐ |

The encrypted database belongs to Android’s On Demand application sandbox. Keep the app installed when checking upgrade persistence. Android can require data removal to install an older version after a database migration.


## 1.1.1 final standalone acceptance

- Install the matching signed flavor over approved 1.1.0. Check the primary profile’s existing Favorites, history, Watchlist, progress, add-ons and provider configuration.
- Add a second viewer, choose an avatar, switch during browsing, compare personal rows, set a reminder and verify that another viewer sees independent records. Exercise the six-profile limit and confirmation before deletion. Verify both startup modes.
- Connect distinct optional Trakt accounts in two profiles, perform sync, disconnect one, and check the other account and native history.
- Check the Release Calendar in portrait, landscape and TV mode. Select dates across Pacific daylight-saving boundaries, change service, enter details and return. Check reminders with permission granted and denied, after reboot and when idle.
- On the Galaxy S25 Ultra check the clock, camera cutout, all four landscape edges, keyboard, back gesture and navigation bar. On Shield confirm D-pad focus in the month grid, avatar picker, provider cards and Cinema Player.
- Exercise a personal MDBList key and any licensed TMDB, Watchmode, JustWatch or TheTVDB accounts. Check uncertain departure dates, unavailable schedules, season boundaries and owner-authorized playback.
- On Shield, open TV Networks immediately below Streaming Services. Check four columns, D-pad navigation across rows, the five Broadcast networks, and return focus after opening an episode. On mobile, repeat in both orientations.
- Check that the Home network row follows the Streaming Services row. Open ABC, BET and AMC. Browse beyond the first program page, search a title, then filter the calendar by its network. Compare the series’ first airing with any current streaming offer before starting playback.
- Check all nine streaming services. Verify a previously saved Zeus title remains in My List or history after upgrade. Check the network, rank, calendar and carousel menus for stale Zeus shortcuts.
- View Featured Releases without interaction for at least two eight-second intervals. Focus the banner, press Left and Right, swipe on the phone, open details, return and try a reminder. Verify trailers start only when selected and future titles do not offer playback.

## 1.1.2 focused checks

On a phone, open the Home drawer over the featured banner. The drawer must cover artwork, dots, arrows and actions and must receive touches within its bounds. Leave it open for more than eight seconds, close it and check rotation resumes after one full interval. Swipe in each direction on the banner.

On TV, move left and right on the banner, browse the navigation rail with the D-pad, then return to a Home row. Confirm position holds during menu navigation and rotation resumes after leaving it. Check Streaming Services, Top 10 and the Release Calendar for the nine dedicated services. Verify all 35 TV networks remain available, including VH1, A&E, History, National Geographic and ESPN. Check an existing saved title and playback position from before the upgrade.

## v1.1.2 source matching

On Shield and Galaxy S25 Ultra, update over v1.1.1 and select the same profile. Check its most recent episode and saved progress. Open the drawer over Home for ten seconds, then close it and leave the banner idle for eight seconds. Verify both manual directions on the remote or touchscreen.

In Playback Providers connect only accounts or media libraries you control. Test the HTTPS server and account, choose a known library item and confirm its identity in the official player. For AIOStreams, install the configured URL and compare a known available episode with an unavailable one. Check that each enabled add-on retains its own sources. Test a daily broadcast and adjacent reunion parts against their original dates. Use Refresh sources after correcting credentials. With an internal source playing, change sources at a known position and verify resume. Review official clips and highlights separately from full episodes.
