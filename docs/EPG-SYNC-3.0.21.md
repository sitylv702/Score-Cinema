# NITEOWL TV 3.0.21 Beta — EPG Sync & Repair

## What this update changes

This incremental update gives the existing live-program displays one shared, source-specific schedule. It continues from the delivered 3.0.20 source, including the TV Guide controls, sharper On Demand home card and CI repair.

The shared schedule serves the TV Guide, Live TV listings, playback information, fullscreen channel information, Quick Switch, relevant Sports/Game Day/Fight listings, Favorites/Recent and home/reminder consumers. Where the original interface intentionally has no program label, such as immersive MultiView tiles, this update does not add one. On Demand movie/series metadata remains separate from broadcast EPG.

### Correct channel and time matching

- Match exact XMLTV channel IDs first. Case-insensitive ID recovery and normalized names require an unambiguous match.
- Reject explicit country, East/West, local affiliate and time-shift feed conflicts during automatic matching.
- Keep separate provider accounts and guide revisions isolated, even when they reuse a channel identifier.
- Add persistent manual channel assignments and global/per-channel time corrections.
- Preserve provider timestamps as instants, then display Pacific Time with daylight-saving handling. A correction is applied once, not once per refresh.
- Omit contradictory overlapping entries and placeholder titles instead of treating them as real shows.
- Keep the selected catchup/replay program in playback information. When Media3 supplies a usable live offset, playback information can follow that delayed timeline.

### Missing listings and refresh reliability

- Keep valid cached listings visible while checking configured sources.
- Allow optional backup XMLTV guides, ordered by priority.
- Fill uncovered time intervals from compatible backups without overwriting or trimming valid primary events.
- Try a small, stream-specific provider request for supported channels with a missing current listing.
- Coalesce concurrent requests, limit background concurrency and reject results from superseded guide settings.
- Default to automatic refresh every six hours while the app is active, with checks on return. Offer manual refresh and configurable intervals.
- Reject HTML/login responses, invalid XML, oversized responses, damaged compressed caches and invalid program intervals.
- Store backup URLs and correction settings encrypted with the existing Android Keystore.

This does not identify programs by analyzing the video or audio. Accuracy still depends on the provider or an appropriately matched backup publishing the right schedule. Unscheduled streams, last-minute changes and feeds without usable listings may still show “No current listing available.” The app does not invent an entry to fill those gaps.

## Where to find the controls

Open **Settings → TV Guide → EPG Sync & Repair**.

Available controls:

- **Fix missing listings / refresh guides**
- **Automatic refresh** and **Refresh interval**
- **Match unique channel names**
- **Use backup guides** and **Backup XMLTV sources**
- **Channel mapping & time corrections**
- **Global time correction**
- **Coverage & diagnostics**

You can also open a channel's options or playback information and choose **Fix program listing / Fix listing**. Assign the exact regional feed when a provider's channel ID is wrong. A positive time correction moves the guide later; +60 means one hour later. Leave corrections at 0 when timestamps are already correct.

No backup subscription or URL is included automatically. Add only a guide you already have access to, matching the actual channel feed you watch.

## Install from your Samsung phone

Download **NiteOwl-3.0.21-EPG-Update.sh** to Downloads, then paste this into the existing Termux session:

    bash "$HOME/storage/downloads/NiteOwl-3.0.21-EPG-Update.sh"

The updater embeds the patch; it does not require a separate patch download. It locates the existing sitylv702/Private-project checkout, checks the exact affected source files, creates a recovery tag, applies the patch, validates the source, commits, pushes and requests the existing banner-release.yml workflow. Repository authentication and signing secrets remain in their current locations.

If the source differs, it stops instead of overwriting it. Unrelated staged or unstaged work is not included. A repeat of a completed update does not make another commit or request another workflow run for the same commit.

After the GitHub run finishes successfully, open the **NiteOwl-3.0.21-signed** artifact:

- **NiteOwl-Shield-3.0.21-beta.apk** — Android TV / NVIDIA Shield
- **NiteOwl-Phone-3.0.21-beta.apk** — Mobile

Install over the existing app. The package stays com.niteowltv.player, with version code 321. The signed workflow still verifies the original signing certificate before providing either APK.

The first EPG load after this update creates a corrected cache namespace. Later visits can reuse that cache. Clearing all app data is not required.

## Preserved behavior and data

- Original package and signing compatibility checks.
- Installed add-ons, credentials, profiles, watchlists, Favorites, history and existing settings.
- Approved mobile banners, On Demand layouts and artwork.
- The existing TV Guide design and sharper home card.
- Live TV, source selection, Sports, replay, playback recovery and MultiView.
- The private, manually triggered signed GitHub workflow and its explicit SDK configuration.

The patch adds no public APK publishing, keystore or private signing credentials. EPG corrections persist across app updates. The existing manual backup/export format is unchanged; this update does not claim that export includes the new correction settings.

## Validation completed

| Check | Result | Scope |
| --- | --- | --- |
| Reader, matching and merge fixtures | 22 passed | Actual production Kotlin; local XML adapter implements the pull-parser interface. Committed JUnit fixtures use KXmlParser. |
| Shared synchronization fixtures | 12 passed | Actual GuideSync with real coroutines and controlled network/Android-storage fixtures. Includes source isolation, concurrent refresh/repair, stale-generation rejection and reset-to-disk recovery. |
| Network adapter fixtures | 9 passed | Exact production Catalog methods, real OkHttp and a local HTTP server. Includes compression, cancellation, failure and short-guide parsing. |
| Persistent cache fixtures | 16 passed | Actual GuideCache with real files/gzip/serialization. Includes old-format reads, corrupt trailer/CRC rejection, invalid interval rejection and failed-write preservation. Android stat/Build are adapted for JVM execution. |
| Encrypted preferences fixtures | 12 passed | Actual preferences code with real AES-GCM and fixture preferences/Keystore key. Includes corrupt state, source isolation, revisions and failed-commit rollback. |
| Time-window fixtures | 4 passed | Actual GuideWindow functions; exact boundaries, gaps and both Pacific DST changes. |
| Kotlin syntax and settings API checks | Passed | Targeted PSI parsing and settings typecheck against minimal Android declarations. These are not a full Android build. |
| Source preservation gate | Passed | 205 approved On Demand source/artwork and Guide-design files unchanged; package/version/signing expectations and shell syntax checked. |

The release workflow now runs the committed parser and program-boundary tests before compiling the release APKs. It also retains the existing production On Demand UI checks.

### Still pending

- Full Android compilation in GitHub Actions.
- Verification of the newly built APKs by the existing signing checks.
- Installation and physical validation on NVIDIA Shield and Mobile.
- Device startup time, scrolling, memory and extended-playback measurements.
- Live results from your own provider and any backup URLs you choose.

No unmeasured latency, frame-rate, provider coverage or APK success is claimed.

## Physical testing checklist

1. Install the correct APK over the existing app. Confirm version 3.0.21 and that your subscriptions, Favorites and settings remain.
2. Open **EPG Sync & Repair → Fix missing listings / refresh guides** once. Check **Coverage & diagnostics**.
3. Compare the same channel in the Guide, channel list, fullscreen information and Quick Switch. Verify the displayed current program against the broadcast.
4. Test a local affiliate and an East/West pair. Confirm they retain their own schedules.
5. Correct one deliberately mismatched channel with **Fix listing**. Confirm the correction propagates to the other displays without restarting.
6. If a channel is offset, test a per-channel correction, then return it to the correct value. Confirm no extra shift appears after refreshing.
7. For a channel with missing listings, test a compatible backup source if you have one. Confirm it fills valid gaps and does not overwrite primary programs.
8. At a program boundary, keep the playback information visible and confirm it changes to the next published program. Confirm a real schedule gap remains unavailable.
9. Play a catchup/replay program and confirm its title remains the selected historical program, including after retrying playback.
10. Browse after disconnecting the network briefly. Confirm usable cached listings remain and navigation/playback recover normally.
11. Return to the Guide after browsing other sections; verify focus, scroll position and the existing premium controls.
12. Check On Demand, Sports and MultiView for regressions. Compare first-fill versus subsequent cached opening times on the device.

If an individual broadcast still disagrees with an apparently valid schedule, record the channel name, regional feed, displayed title/time and the actual broadcast before changing its mapping. The application cannot infer unpublished schedule changes from the stream itself.
