# NITEOWL TV v1.9.9 physical acceptance

Status: pending. Use the TV APK on NVIDIA Shield and the mobile APK on an Android phone. Use authorized playback sources. Record the device, Android version, display mode, wired/Wi-Fi, layout, codec/resolution, result and time of any fault. Redact subscription details, stream URLs and API keys from notes.

## Upgrade and navigation

- [ ] Before installing, record the count of playlists, favorites, recordings, reminders and saved layouts, a sample of their contents, the local ZIP and scaling/playback preferences. Install over 1.9.8.3 without clearing storage. Check Settings shows 1.9.9 and compare the same data. Repeat on mobile.
- [ ] Open each Home card and shortcut. Verify the existing layout and branding. Navigate between sections from deep in a list without scrolling to its top. Only one focused control has a gold border. Check Back and focus/scroll restoration on Shield, touch and landscape on mobile.
- [ ] Use the same subscription and conditions to collect startup, category-open, local list, Quick Switch and first-video-frame timings. Time from input to visible result; record cold and cached launches separately. Take five trials per case and report median and slowest. If a comparable 1.9.8.3 measurement is available, enter it alongside 1.9.9. Note provider delays separately.
- [ ] Open Live TV, Sports and the guide with a 20,000+ channel playlist if available. Scroll, change categories, preview, enter fullscreen and return. Check local ZIP 89108 or your saved market, stations without listings, upcoming programs, time indicator, Refresh EPG and Application Updates.
- [ ] Interrupt a guide/schedule refresh in progress. Previously valid cached information should remain usable within its existing cache policy. Restore connectivity; retry. Test Clear Cache on a separate profile after the continuity check. Verify preferences and subscriptions survive.
- [ ] Verify Game Day upcoming/pregame channels and verified live preview, transition to live without a needless restart, Fight Night live/upcoming filtering, available boxing cards, reminders, and Find Broadcast when no verified channel is offered.
- [ ] Open cached and fresh Sports Highlights. Play an embeddable video; open a publisher-restricted video in YouTube and return directly to the same highlight, filter and position. Check browser fallback on a device without a YouTube handler. Note regional availability.
- [ ] Test Favorites add/remove and Quick Switch. Down, Right, Back must leave the original channel playing. OK commits the highlighted channel. Verify fullscreen Left/Right, Up info and Back to list. On mobile check swipe-up, background/resume and rotation.
- [ ] Check errors with a genuinely unavailable channel, disconnected network, missing guide and a test subscription with a known restriction if available. Confirm useful errors, bounded retries and no exposed credentials. Test app backgrounding and resume with a recording/reminder if available.

## 60-minute NVIDIA Shield MultiView soak

Use a small set of known-good channels, including two verified broadcasts of the same game when available. Record baseline memory, temperature/thermal status if exposed, active stream count and selected audio. Repeat observations at 10-minute marks. Mark unsupported layouts or unavailable provider evidence as unverified. Keep the test running for at least 60 minutes; record stops and duration.

| Elapsed | Actions | Expected observations |
|---|---|---|
| 0–10 min | Launch MultiView from fullscreen Quick Switch. Use two assigned windows. Exercise stacked Fit, Fill and Stretch; cycle Left/Right fullscreen and press Back. | Correct scaling per mode; same players continue; exactly one audible source; Back focuses the last fullscreen window. |
| 10–20 min | Test three and four windows with an empty slot. Wrap fullscreen in both directions; open and dismiss the floating selector. | Empty slots skipped; gold follows focus; selector hides without interrupting playback. |
| 20–30 min | Try six and eight windows within allowance. Replace one channel and remove another. Try an alternative broadcast. | Only the chosen window changes. Vacated stream releases its resource; verified alternatives show the same event. |
| 30–40 min | Exercise nine and twelve windows where hardware and subscription permit. Focus across rows, switch audio and enter/exit individual fullscreen. | Provider/decoder limits handled gracefully; usable UI, correct audio, no persistent black tiles or unexplained stream growth. |
| 40–50 min | Induce a failure on one controllable test stream while peers remain healthy. Then briefly disconnect and reconnect the whole device. | Per-stream recovery is bounded; healthy peers continue during the isolated fault. Device-wide outage is distinguishable. No duplicate connections or repeated manual Retry loop. |
| 50–60+ min | Save, load and swap layouts; change sizes repeatedly. Background, resume and exit the grid. Reopen the same channels. | Retained assignments and audio; no persistent unexpected restarts, crashes, runaway memory/temperature or lingering playback after exit. |
 
Record peak and ending memory, any sustained upward trend across repeated actions, visible freezes, recovery time, connection/decoder-limit errors, thermal throttling and affected versus unaffected windows. Thermal readings may be unavailable. Repeat a shorter navigation, rotation and playback check on mobile. Physical approval requires actual device results.
