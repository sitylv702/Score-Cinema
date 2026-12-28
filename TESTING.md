# NiteOwl TV 1.0.1

Both APK variants compiled on API 35 with version code 2. Signatures match the delivered 1.0.0 debug APK. Fourteen JVM and Robolectric tests passed. JUnit XML is included in tests/results.

Regression coverage includes missing channel IDs, unique XMLTV display names, East and West feed separation, ambiguous channel names, numeric UTC offsets, winter and summer Pacific time, M3U guide discovery, per-stream Xtream guide retrieval, and legacy versus explicitly configured account limits. Navigation and provider-ingestion checks also passed.

The test data came from local fixtures. Live provider coverage, a physical Shield upgrade and simultaneous hardware decoding have not been verified in this build. Provider schedules and available connections determine real results. Subscriptions previously saved with the original Xtream default of one now use the provider-reported count. To deliberately cap an account at one, enter 1 in Edit active subscription.
