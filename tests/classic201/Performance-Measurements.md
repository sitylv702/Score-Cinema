# Controlled performance measurements

The same 21,000-station fixture, including 210 local entries, ran against the original 2.0.0 source and the corrected source. Tests used the host JVM and Robolectric Android SDK 28. Each number below is one observed run. All times are milliseconds.

| Build | Initial classification | Validated disk-index path, new lineup list | Saved locals ready for display, without lineup or EPG |
|---|---:|---:|---:|
| 2.0.0 TV | 354.77 | 24.21 | Unavailable in baseline |
| 2.0.1 Tv | 316.39 | 26.21 | 0.47 |
| 2.0.1 Mobile | 265.68 | 41.60 | 0.51 |

The old disk-hit path fingerprinted every station before reading the index. The new saved-directory path reads only the local display entries. Whole-lineup validation and EPG enrichment happen independently. The final column measures reading, ordering and constructing display rows. It excludes process startup, Android view drawing, provider login and time to playable video. The 500 ms target still needs press-to-visible timing on Shield. Cold results fluctuate with JVM warm-up and storage.

| 2.0.1 Game Day fixture | Open to matchup binding | Binding to player prepared | Binding to first HLS segment request |
|---|---:|---:|---:|
| Tv | 286.9 | 121.6 | 161.8 |
| Mobile | 327.2 | 116.6 | 156.9 |

Game Day used a local mock provider, cached schedules and real Media3 requests. A segment request does not establish hardware-decoded first frame. No paired 2.0.0 time for this identical Game Day workload was collected. The progressive-fetch regression confirms an initial selected-league event is published before the full slate completes. No internet latency or thermal improvement is claimed.
