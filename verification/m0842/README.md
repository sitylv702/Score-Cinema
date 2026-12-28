# NITEOWL TV M08.4.2 · Targeted verification

This is a test build for the NVIDIA Shield and Android phones. The application ID is `com.niteowltv.player`. The version is 4.1.13-M08.4.2 and the Android version code is 459.

The development baseline was M08.4.1 at revision `4344f2bbff87a16fb351474e59956f670f5426ac`. All 1,197 baseline source files matched the saved archive. This update changes Home artwork scheduling, Game Day navigation and insights, and the Game of the Week selector in Sports Center. The startup checks below were completed before the two sports changes. No Home source was changed after those checks.

## Game Day

On the dashboard, a champagne outline shows where OK will act. A gold score and inset side stripe indicate the game with a displayed video frame. Browsing the list keeps that broadcast active. Press Left from a game to focus the video. Right returns to the row you last visited, even if scores have updated. If that row leaves the list, focus returns to the selected game or first available row. OK on a game uses the existing automatic tuner. OK on the video opens the current broadcast list. Back dismisses the list and returns focus to the video. The dashboard outline is removed in fullscreen. Existing fullscreen game controls and FIT scaling remain in place.

Game Insights keeps all market slots allocated. N/A means no verified value is available. The pregame label and source stay visible through play. Spread, moneyline and total are retained independently. A live price cannot fill a missing pregame field. A stored pregame line belongs to one league, event ID, pair of team IDs in order and scheduled start time. A reschedule therefore requires new confirmation. The local store is capped at 128 records with the existing two-day read window. Over/Under is abbreviated to O/U on narrow phones.

## Sports Center

Open Game of the Week and press Up from the matchup to reach the league dropdown. OK opens the choices. Left and Right on the matchup cycle the qualifying cards. Phones also have tap targets. The panel shares the Director follows and favorite teams for the active viewer. Each viewer starts with Following Leagues and may choose All Leagues or one of their followed leagues. An unfollowed individual selection resets to Following Leagues. An empty list offers guidance without substituting a different league.

The existing weekly window covers verified live games and the next seven days. When several leagues qualify, the panel highlights one matchup per league. With a single eligible league, the arrows step through its ranked matchups. Favorites, live game significance, postseason, rivalry and standings inform the order. League membership is checked before ranking.

## Home startup order

M08.4.1 used one local worker for five distinct image files. The movie and show readers could publish a ready poster immediately, including on a cache hit. There was no requirement that the banner or cards be ready. The controlled prior-build test held the local decoder while serving both catalog responses and poster images immediately. Both rows appeared while the local bindings were still empty. This reproduces the reported ordering, although the timing on the actual Shield remains unknown.

## What changed

Home constructs its real masthead and four navigation image views before building the dashboard panels or reading follow preferences. Two dedicated foreground-priority workers handle only the bundled images. Each bitmap retains its approved sample tier and the decoder can ask Android to prepare it for drawing. One shared atlas supplies both Live TV and On Demand.

A one-time Android pre-draw listener checks the local layers. Home does not ask a service, provider, catalog, memory guard or connection status for permission to render. A local decode failure releases its initial wait so a damaged file cannot hold the window through retries. Existing automatic retries remain available.

Catalog requests and poster decoding continue as before. Only inserting a ready poster into the visible row awaits the first branded traversal. The activity can continue processing input and background completions. The check is removed after that traversal. It follows the view across window detach and reattach. A resumed reader verifies that the session and page still apply. No timed startup delay is used.

## Targeted verification

See observations.txt for the individual results. The framework tests use one fresh JVM for each case, Robolectric API 35, native graphics and a paced 60 Hz virtual display. The test observes the real pre-draw cancellation decision, then mirrors the first eligible Home traversal into a native software canvas. It never chooses a later frame to skip blank artwork. Checks cover the wordmark and full-width ribbon, four cards, image detail, bounds, shared atlas and row order. No remote input, focus change or navigation is sent.

These are Android framework results. A physical Shield, HDMI output, real provider timings and account retention after installation require device verification. The software display clock is simulated. Do not use host elapsed time to estimate Shield speed.

## Reproduce

Compile FirstFrame.kt separately with the matching release classes, the unit-test resource package and the unified module friend path, as outlined in ../m084/README.md. Run org.junit.runner.JUnitCore com.niteowltv.ondemand.FirstFrame with a new JVM per case. Set -Dcapture=PATH to save the top portion of the first frame. Connected cases use the public replay inputs identified in ../m084/inputs.sha256 and the same feeds directory as the M08.4 tests. The harness blocks unmatched network requests.

| Case | JVM properties |
| --- | --- |
| M08.4.1 comparison | -Ddevice=tv -Dscenario=race -Dbaseline=true with M08.4.1 classes |
| Forced ordering | -Ddevice=tv -Dscenario=race |
| Fast catalogs | -Ddevice=tv -Dscenario=instant |
| Offline TV | -Ddevice=tv -Dscenario=offline |
| Offline 4K | -Ddevice=tv -Dscenario=offline -Duhd=true |
| Offline phone | -Ddevice=mobile -Dscenario=offline |

The race case holds all local decoder threads on a test latch, then releases them only after catalog and image responses arrive. No artificial pause or test code ships in the app. The offline cases provide no network or catalog fixtures.

A separate optional stress test combined critical memory trim with removing and reattaching the Home view. The test stopped at its attachment check before it could observe a frame. This combination remains unverified and is excluded from the successful cold starts.

## Physical check

Install the matching APK over the existing app without clearing its data. Force-stop NITEOWL TV, launch it and leave the remote untouched. Check the banner, logo and four navigation images before New Movies and New Shows. Repeat with the Shield offline. The local images should remain available regardless of what is in the catalog cache.

ShieldColdLaunch.py is an optional helper for an already authorized test Shield. It checks the installed version, stops only NITEOWL TV and samples the top of Home. It changes no connectivity settings. Review its captures visually. It is a spot check and cannot measure exact frame order. Physical-device approval remains pending.
