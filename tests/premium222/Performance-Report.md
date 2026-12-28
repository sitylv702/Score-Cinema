# Guide sizing and performance

| Flavor and build | Grid viewport (px) | Channel row (px) | Attached rows including partial |
|---|---:|---:|---:|
| Tv Before | 380 | 38 | 10 |
| Tv After | 380 | 47 | 9 |
| Mobile Before | 438 | 48 | 10 |
| Mobile After | 438 | 54 | 9 |

Standard uses eight target rows in the available listings area. Compact targets ten and Large targets seven where touch-size minimums permit. Channel numbers are fitted separately from titles. Timeline widths continue to use real program durations. Typeface, weight and padding were adjusted independently of the fixed guide header. At 1536 × 864, measured Standard TV rows changed from 38 to 47 pixels, while labels shrank from about 18.6 to 12.5 pixels. The host baseline already showed ten rows. Meeting the requested eight-row Standard target increased host row height. Check the physical Shield result against the oversized-row observation. Compact remains available for a denser grid.

Home publishes disk-cached schedules before network results, shares the existing request throttling and restricts logo downloads to visible batches of cards. Leaving Home cancels its observers. Connected startup latency, frame pacing, decoder stability and 4K artwork appearance remain unmeasured. Test values below are host workload observations. No hardware speedup is claimed.

Mobile warm host Activity creation • Approved median 30.68 ms / Candidate median 10.66 ms. Seven samples after one warm-up. Excludes first video frame and network.

Tv warm host Activity creation • Approved median 24.56 ms / Candidate median 12.38 ms. Seven samples after one warm-up. Excludes first video frame and network.

**TV Phase95Benchmark**

PERF dashboard 11.069716,12.379016,11.713625,13.359953,17.869291,12.906311,10.948683
PERF catalog 0.007141,0.001633,0.001332,9.71E-4,0.001051,9.01E-4,9.92E-4
PERF requests 1

**Mobile Phase95Benchmark**

PERF dashboard 10.662074,9.606253,9.784663,10.744466,9.480454,11.251811,13.800819
PERF catalog 0.008032,0.001843,0.001422,0.001342,0.001192,0.001883,0.001503
PERF requests 1
