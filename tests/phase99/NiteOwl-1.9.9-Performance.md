# NITEOWL TV v1.9.9 performance measurements

The paired comparison used compiled production classes from the approved 1.9.8.3 and the 1.9.9 candidate, on the same host with Java 17, 256 MB initial and 512 MB maximum heap. Each process performed two warm-ups and seven timed iterations. Measurements are elapsed milliseconds. This is CPU-side processing on deterministic fixtures. Network transport, rendering and decoder startup are outside these intervals.

| Operation | Results in each version | 1.9.8.3 median ms | 1.9.9 median ms |
|---|---:|---:|---:|
| Schedule candidates | 5040 | 63.199 | 24.386 |
| Guide event recognition | 30 | 25.190 | 5.096 |
| Alternate broadcast lookup | 6 | 89.359 | 9.999 |
| Guide program lookups | 21000 | 0.220 | 0.441 |
| Cached fight-card filtering | 80 | 5.675 | 5.388 |

The playlist had 21,000 stations, 210 stations with 24 guide entries each and 30 distinct matchups. Fewer channel checks and earlier exclusion of inactive listings reduced the work for alternate broadcasts. Both versions returned six alternative stations on this fixture. The guide lookup and 100-card Fight Night fixture are controls. Their functions were unchanged. Host timings have sampling and JIT variance, especially below a millisecond. The harness source and measure.sh are in tests/phase99.

## UI and cache observations

TV host-side Android activity and mock-server observations follow. For dashboard and catalog, values are medians of seven warm repetitions. Highlights is a single observation. The baseline ran the two relevant suites together; the candidate ran the full regression suite, which changes class warm-up. Treat these as observations, not evidence of a change in user-visible launch speed.

| Case | 1.9.8.3 | 1.9.9 |
|---|---:|---:|
| Dashboard Activity creation, ms | 35.5672 | 14.3042 |
| Warm 21,000-channel lineup access, ms | 0.0014 | 0.0013 |
| Playlist server requests across warm iterations | 1 | 1 |
| Cached Highlights Activity to card binding, ms | 527.588291 | 204.9274 |

Additional candidate measurements are single observations using a 20,009-row local market fixture and controlled Game Day media server. Preview preparation and first segment request are distinct from a decoded frame on the Shield.

- Local category 20009 rows, ms: first=232.072354 warm=0.025368 equivalent lineup=45.071376
- Fixture open-to-visible-matchup-binding ms=337.73782; selected-match-binding-to-preview-prepared ms=285.645621
- Fixture selected-match-binding-to-first-segment-request ms=327.143842

Raw paired samples in ms, baseline followed by candidate.

```text
schedule candidates count=5040 ms=[86.910142, 68.708861, 61.654677, 62.494424, 63.184642, 63.198533, 207.834656]
guide event recognition count=30 ms=[35.614083, 25.189573, 23.985941, 25.968958, 22.698452, 27.096205, 22.530269]
alternate broadcast lookup count=6 ms=[90.046945, 89.622555, 89.347512, 89.359329, 93.539534, 86.185168, 86.692153]
guide program lookups count=21000 ms=[1.072576, 0.279581, 0.221013, 0.220101, 0.202025, 0.201443, 0.201654]
cached fight-card filtering count=80 ms=[9.15027, 7.268957, 6.27538, 5.340692, 5.091137, 5.674516, 3.616916]

schedule candidates count=5040 ms=[22.896561, 24.386024, 24.403701, 27.213952, 22.898634, 23.696516, 129.996025]
guide event recognition count=30 ms=[7.222998, 6.146176, 4.501759, 4.337282, 5.095995, 5.203596, 4.540308]
alternate broadcast lookup count=6 ms=[11.366167, 10.254683, 11.446487, 9.273035, 8.975025, 9.999139, 7.770352]
guide program lookups count=21000 ms=[1.302331, 0.34567, 0.281594, 0.440703, 0.463388, 0.467815, 0.434584]
cached fight-card filtering count=80 ms=[8.578659, 6.833381, 6.202932, 4.572475, 5.387983, 5.261985, 3.806052]
```

Cold process start, touch-to-photon or D-pad latency, real channel switching, hardware first frame, dropped frames, sustained CPU/RAM use and thermals require physical measurement. The checklist specifies comparable input-to-screen intervals and device observations.
