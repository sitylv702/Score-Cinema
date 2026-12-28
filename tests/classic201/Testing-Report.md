# Classic 2.0.1 correction and regression testing

| Check | Result |
|---|---|
| Release variants | TV and mobile production variants assembled and release vital lint completed. Binary package `com.niteowltv.player`, version 2.0.1, Android code 35. Both binary manifests omit debuggable and test-only flags, instrumentation and the developer DiagnosticsReceiver. |
| Signing and alignment | The public certificate exported from the recovered private backup matched both distributed 2.0.0 APKs before signing. Each final APK then passed apksigner verification and 16 KiB native alignment checks. |
| TV automated suite | 122 passed. |
| Mobile automated suite | 122 passed. |
| Local Channels | Fixture verifies cold classification, saved-directory restoration, station identity retention and market ordering. See Performance-Measurements.md. |
| Guide navigation and sorting | A held Down is passed to the native list within the grid and consumed at its lower boundary. The category menu exposes Guide actions. Stable ordering covered with all seven buckets and unchanged membership. |
| MultiView origin | A host-side Activity test exercised the Quick Switch MultiView action from Game Day mode, verified the separate Activity intent with the current channel, retained parent view and finished child. Existing tests cover fullscreen cycling, independent replacement, scaling and focus. Test every actual launch screen on device. |
| Favorites and Highlights icon | Exercised Add/Remove in the fullscreen action dialog and checked favorite membership and player identity. Loaded the vector in Android resources for each variant. Optical alignment and touch feel require devices. |
| Game Day | Targeted tests cover score/status parsing, Friday race-session vs Sunday race date, Pacific date boundaries, league priority, partial results, subscription-independent visibility, broadcast rejection/verification, and pregame-to-live preview continuity. Sampled additional public feeds using the application parser. See coverage TSV. |
| Regression scope | Existing guide, ZIP, Favorites, sports filtering, Fight Night, artwork, Highlights external playback, Quick Switch, MultiView, stream recovery and update validation suites executed. Case-level results are included in the source ZIP. |

Original and new signer SHA-256: `9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837` (CN=NiteOwl Fresh Debug).

**Physical verification pending.** No Shield or Android phone was attached. Device installation over real 2.0.0, retention of actual customer data, press-to-visible timing, long-press behavior on a real remote, focus/scroll restoration under memory pressure, decoder limits and provider availability require the physical checklist. The ordinary Activity back stack retains the launch page; host tests do not establish restoration after Android kills the entire process. No paid subscriptions were activated.

## Signed file SHA-256

- NiteOwl-TV-2.0.1.apk — `91ad972eea193142b29690401355e07fd7892c0322df9e364dd74cede9561fdf`
- NiteOwl-Mobile-2.0.1.apk — `1527730aee89442f584dcc251bd6d989ed5bf7ab03b19184862f80bd68783c6c`
