# Sports Highlights

Sports opens All Sports. The Sports Highlights destination sits directly below Fight Night & PPV. The banner and filter artwork are slices of the supplied 29449.png. Native focusable views render the sidebar, navigation and two video rails. Static example clips, counts, dates, badges and focus glows are excluded.

## Publisher feeds

Each request goes to YouTube's official channel Atom endpoint. The app checks the publisher identity on the feed and each entry. The channel allowlist includes the NFL and New England Patriots, NBA, MLB, NHL, UFC, Top Rank Boxing, Matchroom Boxing, Major League Soccer, March Madness and ESPN College Football. The club and broadcaster channels supplement their corresponding league. Soccer coverage is MLS. NCAA coverage is primarily March Madness basketball and ESPN college football. Coverage depends on what those publishers put in their recent uploads.

The app accepts sports recaps and individual plays from these publishers when the event date can be established. A publisher-labeled event timestamp or recording timestamp can establish the instant. A dated matchup can be corroborated against the cached official schedule for the league and both participants. An explicit publisher event date without a precise time is treated conservatively at Pacific midnight. Date conflicts, archive and repost labels, unknown event dates and expired clips are filtered out.

Today uses the event’s Pacific calendar day. Recent uses earlier Pacific days within a rolling 72-hour window, ordered by the newest verified event. Both shelves and their View All grids use the same catalog. Publication time is checked for plausibility. The empty state reads “No recent highlights available”.

The official channel-feed format is documented at https://developers.google.com/youtube/data/guides/push_notifications . No server-side push subscription is required for device polling. Only recent feed entries are available; the app does not claim a complete searchable video archive.

## Metadata and credentials

The public feeds work without a Google project, API key, OAuth token or subscription. YouTube Data API v3 can provide additional details such as ISO 8601 duration and embedding flags, but requires a configured project and quota. This release uses public feeds and publisher playback metadata. It ships no API credentials. Missing durations are omitted until supplied by the feed or observed during playback. A duration obtained from the official player is remembered for subsequent card views. Data API reference: https://developers.google.com/youtube/data/v3/docs/videos and https://developers.google.com/youtube/data/determine_quota_cost .

## Playback and caching

The dedicated viewer embeds the official IFrame player with the application's HTTPS base URL. It delegates video, seeking, ads, region checks and availability decisions to YouTube. It records elapsed position and duration locally. Users can open the publisher's watch URL in YouTube or a browser at any time, including after an embedding failure. A separately installed player controls its own progress. No video files are downloaded and the Highlights viewer never opens an IPTV session. See https://developers.google.com/youtube/iframe_api_reference and https://developers.google.com/youtube/terms/required-minimum-functionality .

The device keeps the last successfully parsed feed, uses conditional ETag requests when available, limits concurrent refreshes, backs off on rate limits and preserves cached listings on failure. Metadata older than 30 days is excluded. Images use bounded memory and HTTP disk caches. Only the first group of cards in each row is bound initially. More adds cards progressively.

## 1.9.8.1 publisher-blocked playback

For IFrame errors 101 and 150, the player immediately sends the selected video's HTTPS watch URL to the official YouTube app. It remembers that publisher decision on this device for seven days. A repeat selection within that window skips WebView creation. HTML5-player failure (5) or missing player identification (153) also triggers external playback for this visit, without caching a publisher restriction. Removed/private videos retain their unavailable state.

Android TV prefers YouTube for Android TV, and mobile prefers YouTube for Android. If neither can handle the request, the app uses an available installed browser. A successful handoff closes the intermediary activity so Back returns to the highlights list. Each launch is explicitly targeted; the app creates no resolver chooser. External app login, age checks or regional availability remain under the publisher's control.

## 1.9.8.2 hidden playback check
The dashboard opens known external-only videos directly. On first selection the viewer keeps its WebView transparent and its controls hidden until YouTube reports PLAYING. A failure or startup timeout returns the selected video ID to the dashboard and finishes the viewer. Only the dashboard dispatches the external watch intent. Returning from that activity restores the highlight, league and saved scroll offsets.
