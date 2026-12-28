# NITEOWL TV 3.0.31 · Build 344

The [published release](https://github.com/sitylv702/Night-Owl-Tv/releases/tag/v3.0.31) contains two signed APKs, their two-file ZIP and SHA-256 checksums. The Shield APK installed over the published 3.0.30 APK on the test emulator. Both flavors use `com.niteowltv.player`, version code 344 and the existing RSA certificate.

## What changed

- Guardian Pro samples an active live player or floating window every 750 ms. A MultiView pane normally uses a one-second interval. A warning uses 1.5 seconds of evidence since the last observed progress. The first ordinary retry can start after 3 seconds of sustained loss plus 200 ms backoff. Frozen pictures with an advancing clock get more time. Initial preparation, explicit seeks, ads, thermal pressure and provider retry intervals have separate handling.
- Adaptive tracks use the bandwidth estimate with headroom. When every lower track is still too expensive, the app selects the lowest available rate from the eligible set. Stable playback can restore the prior limit even in a short MultiView buffer. Manual track overrides remain in effect.
- Alternate selection rejects conflicting listings and time-shifted feeds. Sports substitutions need a current event match. Stale score and fight status checks remain enabled. Coalesced scoreboard requests and a cached local-day range reduce repeated sports work.
- Live navigation checks focus before opening a preview. The guide reuses matching logos and checks short listings directly. Timeshift tracks the shared file position across reads and writes. Its rolling limits, Restart Show checks and GO LIVE remain in place.
- Home artwork respects the display and heap budget. Trimming invalidates pending decodes. Text gradients follow resized type. On Demand retains its separate NEXUS controls, shortens the featured-art fade and avoids duplicate artwork requests.

## Android measurements

Measurements used an Android 11 x86_64 emulator with system animations disabled. The signed Shield builds ran in order, 3.0.30 then 3.0.31. The first launch after each installation was recorded separately and excluded from the cold-start medians.

| Measurement | 3.0.30 (343) | 3.0.31 (344) |
| --- | ---: | ---: |
| First launch after install or upgrade | 1,876 ms | 1,224 ms |
| Force-stop cold start, median of 3 | 1,351 ms | 1,315 ms |
| Hot resume, median of 3 | 137 ms | 108 ms |
| Focus input to first changed draw, median of 6 | 11.5 ms | 10 ms |
| Tune to first frame, median of 5 recorded samples | 110 ms | 114 ms |
| Warning after observed buffering | Unavailable | 938 ms |
| Failed player retired after observed buffering | 6,633 ms | 2,443 ms |
| Verified backup rendered after observed buffering | 7,779 ms | 2,783 ms |
| Home total PSS, one snapshot | 107,694 KiB | 106,990 KiB |
| Frames flagged as janky during the short input sequence | 1 of 7 | 0 of 6 |
| Median GPU frame time in the same sequence | 16 ms | 10 ms |

The input, tuning, recovery and data checks used instrumented copies signed with a temporary emulator-only certificate. The released APKs retain the original certificate. Synthetic encrypted subscriptions, buffer preference and ZIP code survived the test upgrade. No personal account was used.

For the interruption, two moving HLS segments played before the test server held the third for 22 seconds. The probe sampled at roughly 25 ms intervals until a new player rendered a frame from the expected matching backup. Each version had one interruption. Timing starts at observed buffering. Guardian measures from the last known progress, so the warning can appear sooner than 1.5 seconds after the probe first sees buffering. The previous build exposed no warning field. Its raw -1 denotes an unavailable observation.

The first 3.0.31 channel change had a negative manifest-to-frame interval. The subintervals are unreliable. Excluding the first sample for both builds gives 108.5 ms and 105.5 ms. The five-sample direction reverses, so these data do not establish a channel-switching speedup. The frame, GPU and memory samples are too small to infer sustained performance. No usable CPU percentage was recorded.

## Controlled JVM workloads

The same TV test harness used two warmups and seven timed trials per workload on separate GitHub runners. Values are medians in milliseconds except the request count, measured once. They describe the entire operation named in the row. Runner load and JVM warmup can materially affect these timings.

| Workload | 3.0.30 | 3.0.31 |
| --- | ---: | ---: |
| Find an eligible alternate among 20,000 stations | 102.069 | 3.997 |
| Sort and index 20,000 stations | 37.018 | 23.798 |
| Look up 10,000 guide entries | 0.482 | 3.495 |
| Cached sports candidate lookup | 0.0505 | 0.0008 |
| 2,048 rolling buffer writes including setup and cleanup | 6.706 | 9.777 |
| Sample 12 healthy panes 3,600 times each | 1.388 | 2.787 |
| Scoreboard requests for four concurrent loads | 8 | 2 |

The guide, rolling writes and pane sampling took longer in these trials. The 12-pane test exercises monitoring logic only. Physical decoders, real provider traffic, long sessions, actual sports feeds, battery use and physical Shield or phone performance were not measured. No stream can be guaranteed interruption-free.

## Verification and traceability

| Release test cases | Shield | Phone |
| --- | ---: | ---: |
| Playback, UI, guide, sports and recovery | 75 | 74 |
| On Demand, NEXUS and profile policies | 69 | 69 |
| Total | 144 | 143 |

All 287 release cases passed with no skips. Counts include shared tests run for both flavors. A previous candidate failed the frozen-picture test. The corrected build preserved the existing assertion and passed. The signed upgrade, source isolation checks and emulator phases are additional checks.

- [Final source](https://github.com/sitylv702/Private-project/commit/57dfbf5db9a18fef998aa851c6f622acf52c273f) and [build, tests and emulator run](https://github.com/sitylv702/Private-project/actions/runs/49135057939)
- [Reference run](https://github.com/sitylv702/Private-project/actions/runs/49127484720) supplied the 343 JVM measurements. Its unpublished 344 APKs were superseded.
- [Public delivery verification](https://github.com/sitylv702/Night-Owl-Tv/actions/runs/49138103026) verified Android v2 and v3 signatures, checked all three SHA-256 hashes, and downloaded all four assets anonymously for byte comparison.
- [Test list](release-tests.csv), [JVM trials](benchmarks.csv), [signed startup measurements](startup.txt), [instrumented playback](playback.txt) and [checksums](https://github.com/sitylv702/Night-Owl-Tv/releases/download/v3.0.31/NiteOwl-3.0.31-SHA256.txt)

Certificate SHA-256 `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`
