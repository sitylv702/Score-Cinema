# How to read the M08 evidence

These files document host-side verification. None is a physical device photograph. The file names Shield and Phone designate the tested APK flavor or viewport.

| Capture | Method | Important limits |
|---|---|---|
| Command-tv, Command-mobile | Robolectric native graphics with the real Command Center view and async resources | Empty profile, no signed-in news feed. Each capture waits for all four card resources to decode. |
| Alert-Shield, Alert-Phone | Native Android overlay test, fixed logo inputs and replayed event | Synthetic test score. The video layer has no live stream. |
| GameDay-4K | Robolectric native graphics, sports fixture | Layout evidence only. Android hardware video surfaces are outside the captured view. |
| Feature images | Chromium running packaged On Demand HTML, CSS and JavaScript with replayed provider inputs | The host bridge was substituted. Artwork is real provider media, and availability and rights can vary. |

The harness code here is excluded from release builds. The tests in the application test directories cover the underlying tuner and end-of-game behavior. Retain any fixture and screen evidence as internal QA records.
