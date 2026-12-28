# NITEOWL TV 3.0.32 · build 345

[Release and changelog](https://github.com/sitylv702/Night-Owl-Tv/releases/tag/v3.0.32) · [Detailed changes](changes.md) · [SHA-256](NiteOwl-3.0.32-SHA256.txt) · [Exact app source](https://github.com/sitylv702/Private-project/tree/ebe97fb660a9953b0d5d391ec0e7a5f75c37c741)

**Release assessment.** The final signed pair passed signature verification, the package and upgrade checks, 353 automated tests and the Android emulator scenarios. The paired measurements did not establish a sustained material slowdown in playback, memory, startup or remote response. They did expose slower Game Day results and one larger group of dropped frames. The sample is too small to rule out regressions on individual devices. Cold start missed the 1.5-second goal by 56 ms in this emulator run. Treat the Game Day, dropped-frame and cold-start numbers below as outstanding performance concerns.

## Before and after

Measurements used Android 11 x86_64 emulators with animations disabled. They do not establish NVIDIA Shield performance. For the first comparison, the published Shield APK was installed first and then updated in place. Timings are milliseconds. An observed hot resume differs from a warm restart after an activity is destroyed.

| Measurement | 3.0.31 | 3.0.32 |
| --- | ---: | ---: |
| First launch after install or upgrade | 1,753 | 1,456 |
| Force-stop cold start, median of 3 | 1,547 | 1,556 |
| Hot resume, median of 3 | 143 | 148 |
| Remote input to changed focus draw, median of 6 | 11.5 | 9.5 |
| Home PSS, one sample in KiB | 110,005 | 81,043 |
| Android frames flagged as janky during the short navigation trace | 2 of 8 | 0 of 6 |
| Guardian warning after buffering was observed | 909 | 923 |
| Failing player retired | 2,411 | 2,436 |
| First frame of verified backup | 2,787 | 2,796 |
| Channel command to first frame, valid samples | 89 (5) | 80 (4) |
| Game Day board, one opening | 257 | 269 |
| Cached Game Day rows, one opening | 314 | 445 |
| Playback PSS, median of 3 in KiB | 99,109 | 118,890 |

### Follow-up for playback memory and Game Day

The first run's playback PSS was 20% higher on 3.0.32. The earlier intermediate run had shown the reverse. To resolve this, the [existing performance job](https://github.com/sitylv702/Private-project/actions/runs/49153006397) used the same APKs for four paired comparisons, alternating order and starting with empty profiles. For A = 3.0.31 and B = 3.0.32 the order was AB, BA, BA, AB. Each installation used a fresh synthetic schedule, a short paced MPEG-TS test and local HLS tuning. [Raw samples](paired/playback.txt) and [summary](paired/summary.json) are included.

| Repeated measurement | 3.0.31 | 3.0.32 |
| --- | ---: | ---: |
| Median Game Day board draw in ms | 276.5 | 358.3 |
| Median first usable cached rows in ms | 499.2 | 548.6 |
| Range of cached rows in ms | 55–587 | 212–797 |
| Median process CPU time to the cached draw in ms | 543.5 | 635.5 |
| Median Game Day PSS in KiB | 116,111 | 113,055 |
| Median process PSS during playback in KiB, 12 samples | 105,079 | 105,624 |
| Median process CPU as a fraction of one core during playback | 68.3% | 67.2% |
| Median process write bytes during the same window | 225,280 | 8,192 |
| Median bytes in local rolling files | 213,380 | 0 |
| Playing at the sampling point | 12 of 12 | 12 of 12 |
| Total rendered decoder frames | 272 | 260 |
| Total dropped decoder frames | 2 | 6 |
| Samples with a dropped frame | 2 of 12 | 2 of 12 |
| Median HLS tune across valid measurements in ms | 131 (20) | 137.5 (18) |

Each playback sample spans roughly 1.85 seconds, including the tune. PSS is proportional set size for the whole app. CPU comes from elapsed process CPU time divided by elapsed wall time. Writes use the process write counter and include ordinary app operations. No transport recorder thread or rolling bytes were observed on 3.0.32. Process writes fell 96.4%. The difference in median playback PSS was 545 KiB, roughly 0.5%. Two out-of-order channel timestamps were excluded from the follow-up.

Five of the six new drops occurred together in one sample. No drops were counted for either version in the first three-sample comparison. Both the number of samples and the clips are short. The new release rendered fewer frames in aggregate, and these spot checks do not measure uninterrupted playback or prove that the decoder remains stable during a full game. The 250 ms board and 500 ms cached-row targets were missed on the follow-up emulator. Three of four matched openings had slower cached rows. The large spread makes the size of the difference uncertain. Tests showed that a fast result can appear before the slow league finishes. A live ten-second wait was not reproduced on the user's device.

### What was tested

| Test | Shield or TV | Phone |
| --- | ---: | ---: |
| Playback, sports, guide and navigation | 108 passed | 107 passed |
| On Demand | 69 passed | 69 passed |
| Failed, skipped or errored | 0 | 0 |

These are 353 test executions across both release variants. Many cases run on both platforms. The suite includes JVM tests and Robolectric simulations. See [suite totals](final/tests.csv) and [timings from the test host](final/benchmarks.txt). The [build job](https://github.com/sitylv702/Private-project/actions/runs/49150244171) also ran the On Demand integration, isolation and player protection checks. The other test runs below do not count toward 353.

- **Sports verification.** In a simulated schedule test a competing league waited 2.5 seconds. The primary NFL response said scheduled and the fallback supplied live evidence. The confirmed result reached the subscriber in 35.4 ms on the TV test host and 24.8 ms on the Phone test host. Three additional concurrent reads left the request count at one primary and one backup. These timings cover synthetic data. They do not measure a live provider's latency. On December 13 at 10:06 AM Pacific both ESPN hosts returned 13 NFL games and the sampled event and competition agreed on in-progress status, first quarter, 12:47. The two hosts can share an upstream delay. Other candidates gave unavailable or empty responses in that check. An empty response was not treated as proof that a game had yet to start.
- **Guardian Pro.** One controlled HLS stall per version held a segment for 22 seconds. The measurement starts at the first observed buffering state after video was playing, sampled approximately every 25 ms. It ends on an observed frame from the alternate fixture with the same guide ID. A sub-second warning after that starting point is possible because Guardian also tracks time since the last progress. A successful failover on this fixture cannot guarantee recovery across providers or a missing backup.
- **Ranked MultiView.** Automated cases cover every layout and limits from zero to twelve, duplicates, stale data, one-game handling and overflow. In the Android emulator six eligible synthetic games met a five-stream account limit and a reported decoder budget of nine. Five panes showed pictures in 4,862 ms, the sixth stayed empty, audio moved to the second player and the other players were retained. Total process PSS at that point was 135,844 KiB. This test used local fixtures. Nine or twelve simultaneous real broadcasts were not decoded in this test.
- **Popup and switching.** The TV emulator received Up, Right, Left and OK on a passive Red Zone notification. The advertised broadcast played, and one Quick Switch action returned to the original. Playing was observed after 459 ms and 434 ms respectively. The Phone emulator received touchscreen taps, with playback observed after 605 ms and 589 ms. These observation intervals include a fixed 400 ms wait. Today's Events opened the first fixture from one card selection in 1,316 ms. Right, Right and Left showed the expected games after 218, 224 and 221 ms, using the same player. Back restored focus to the last game. The four reminder modes, transitions, stopped clocks, duplicate alerts and popup focus were covered by automated tests. No live commercial broadcast was used.
- **Upgrade.** The original signed Shield APK installed over 3.0.31 in the emulator. Both delivered variants use package `com.niteowltv.player`, version code 345 and the existing certificate `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837`. Instrumented runs used separate temporary signatures on disposable copies, preserving the release files. Synthetic source records, ZIP and normal buffer preferences survived. A seeded live ring file and obsolete preferences were removed. An unrelated file was retained. The packaged DEX checks found no old recorder, rolling data source or recorder thread identifiers. Provider catch-up paths, replay exclusion rules and cleanup keys still contain some legacy terminology by design.
- **Picture check.** Screenshots showed the four approved Home cards, owl, skyline, score cards and live indicators on both versions. For 7,200 center-region samples of a moving SDR fixture, the 5th, 50th and 95th percentile brightness codes were 33, 130 and 237 before and 33, 122 and 237 after. These were different video frames. The test checks for visible variation and gross range changes. It cannot certify black levels or color accuracy. There is no evidence from this exercise that a global video transform is warranted.

### Evidence and boundaries

- The [early baseline](reference) came from [the published 3.0.31 build before app changes](https://github.com/sitylv702/Private-project/actions/runs/49147090151). The separately provisioned machine produced very different startup and CPU numbers. Paired comparisons use the same machine for both versions.
- The [intermediate trial](draft) is retained for transparency. Its Android Game Day process failed after the unit tests passed. A framework-reserved tag used for row logos was replaced by a view-owned field. The corrected app passed the Game Day probe. See [intermediate job](https://github.com/sitylv702/Private-project/actions/runs/49148211053).
- [Signed launch trace](final/startup.txt), [playback, migration and switch trace](final/playback.txt), [additional device trace](device/playback.txt) and [touch and grid job](https://github.com/sitylv702/Private-project/actions/runs/49151479797) provide the underlying observations. The first channel sample on 3.0.32 had a render timestamp before its reported manifest timestamp. It is shown in the raw log and excluded from timing summaries.
- No physical NVIDIA Shield, 4K television, Fire TV, Android phone or private IPTV subscription was attached. Natural program breaks, every sports league, HDR, long playback, live provider throttling, decoder exhaustion, every guide listing and the previously reported intermittent web reload remain unverified on the user's hardware. The tests do not establish zero buffering or continuous stability.

### Published assets

The [publisher](https://github.com/sitylv702/Night-Owl-Tv/actions/runs/49153907242) verified both APK signatures under v2 and v3 against the original certificate, rebuilt only the distribution ZIP from the unchanged signed files and checked SHA-256. Each APK in the ZIP was byte-identical to its standalone file. All four public assets downloaded without authentication and matched the local files and GitHub digests. The public changelog is on the [release page](https://github.com/sitylv702/Night-Owl-Tv/releases/tag/v3.0.32).
