## What changed in build 345

### Playback and storage

The previous release already included rapid Guardian sampling, track adaptation, recent failure history, guide and playlist indexes, window-specific recovery, and resource limits. This update keeps those changes. Guardian uses the active player's existing checks. Stream changes use the current player path, check event identity and retain a route back. A missing match leaves the current program in place. A failed tune can interrupt playback while the app restores the previous route. The switch guard waits for a picture, remembers failed targets for 60 seconds and bounds its history at 16 entries.

Both APKs drop the local transport recorder, rolling store, seeking UI, settings and Timeshift diagnostics. The upgrade removes old live ring files in the dedicated cache directory off the UI thread. It leaves unrelated files, the normal player buffer setting, user-initiated recording and On Demand controls intact. GO LIVE returns to the live source. Restart Show uses the provider player window or an eligible archive with a verified listing. A provider restart may be unavailable on a particular channel. Returning from a Red Zone switch does not preserve a local delayed copy.

Resource checks sample app CPU, heap pressure and thermal signals alongside the active player. Buffer stress defers optional work. This does not create another background service. Provider connection allowances and decoder capacity vary by device, resolution and video format. Android's reported AVC instance count and the app memory budget are estimates. A low-bitrate test stream cannot establish a safe 4K stream count.

### Sports

The old schedule path waited for a batch of feeds and refreshed at the speed of that batch. A delayed response could leave early boxing results on screen while other leagues waited. Game Day now reads a shared memory or disk snapshot first, publishes league results independently, defers secondary fight work and reuses broadcast matching and logo bindings. Unresolved categories show a loading state. The paired measurement covers opening Game Day from an already loaded Sports screen with a small valid cache. It does not reproduce the original playlist, network or ten-second delay.

The active score refresh target is seven seconds, including the five minutes before scheduled start. Freshness, rate limits, retries and the provider update cadence still govern the observed delay. A scheduled start can request another check. LIVE requires positive evidence. The app keeps verification timestamps, checks opposing teams and event identity, and rejects invalid transitions and stale results. The same scoreboard data supplies the sports screens, notifications and ranked windows. Red Zone requires an explicit provider signal. A paused clock cannot establish a break. Supported cues include explicit timeout, halftime, intermission and ad metadata. New play evidence can trigger a return reminder. Feeds without these fields can miss reminders.

- With fullscreen controls hidden, Up selects a Sports Director alert. Left or Right changes the focused action, OK activates it and Back dismisses it. A passive alert leaves playback alone. Return to Game is available in the player controls and Quick Switch after a successful switch.
- Followed Teams Only is the default for break reminders. The alternatives are Currently Watching, All Live Games and Off. Monitoring consumes score and timed metadata without opening another video stream.
- Today's Events passes its active filter and row order to fullscreen playback. With controls hidden and no popup focused, Left or Right cycles eligible events. Back restores the last event on Home.
- Open Ranked MultiView ranks eligible games and checks the connection and decoder budgets before assigning panes. It excludes repeat games, repeated URLs, expired options and ambiguous airings. Use Other live games from a pane to replace a game when more are available. A single available stream uses fullscreen with event navigation.

| Playable games after limits | Layout |
| --- | --- |
| 0 | Keep current playback |
| 1 | Fullscreen |
| 2, 3 or 4 | 2, 3 or 4 panes respectively |
| 5 or 6 | 6 panes |
| 7 or 8 | 8 panes |
| 9 | 9 panes |
| 10 through 12 | 12 panes |

Any unused pane stays empty. When more than twelve games qualify, the top twelve are eligible for the grid, subject to lower hardware and provider limits.

### Picture and On Demand

The skyline and On Demand banners use less dimming over artwork. Dashboard bitmaps prefer ARGB_8888 and decode at background priority. The decoder and surface retain normal source and display color negotiation. No global color, contrast, saturation, range conversion or sharpening filter was added. The SDR check samples central screenshot pixel brightness. It does not measure calibrated display luminance. Real HDR10, HLG, Dolby Vision, TV black levels and IPTV source metadata need physical display and source checks. The origin of a washed-out live feed remains undetermined.

NEXUS activation follows visible On Demand owners. Leaving the last owner closes the gate, cancels optional tasks and requests, and retains saved preferences and history. The emulator checks both the operational gate and the engine instance outside On Demand. They are point-in-time checks. Existing app recovery, EPG, Fight Night and MultiView tests are preserved where applicable. The old rolling-recorder tests were retired with the feature.
