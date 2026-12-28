# Sports Highlights playback correction • v1.9.8.2

Android TV and mobile debug APKs were built from the v1.9.8.1 source. Package com.niteowltv.player, version code 30. Both APK signer SHA-256 digests match the corresponding v1.9.8.1 APK. Both APKs passed zip alignment checks.

Targeted Android host tests passed: 7 on TV and 7 on mobile. The dashboard receives a one-use result from the finishing viewer and performs the external launch. A known restriction routes directly from the dashboard. For a new video, the WebView starts transparent and the transport bar is hidden until the official player reports PLAYING. Both flavors exercised hidden rendering during unstarted, cued and buffering states, revealing internal playback on confirmed playing state, and automatic handoff of the exact video ID for publisher errors 101 and 150, repeated callbacks, a subsequent selection with a remembered restriction, expiry and internal playback entry, app package priority, browser choice and absence of a supported handler. Existing Highlights tests covered catalog filtering, cache behavior, restoring focus after an external handoff and return, and the fullscreen and external watch actions. The controlled IFrame JavaScript test also passed. These are targeted tests; the full app regression suite was last run for v1.9.8.

Physical verification pending. On Shield and phone, select a previously unseen restricted video in a scrolled league row. Verify that no embedded warning flashes. Confirm the correct video opens in YouTube without confirmation, then press Back and verify the same filter, focused card and scroll position. Select it again to confirm a direct handoff. Try a playable clip to confirm internal playback, and a device with a browser but no YouTube app to confirm browser routing. Publisher account prompts and OS or browser behavior require device testing.

NiteOwl-Mobile-1.9.8.2.apk SHA-256: f683bb4bdc73bb5601bb912cfb8a0159aaec1ffe6cf3beebc6c9783291e2e758

NiteOwl-TV-1.9.8.2.apk SHA-256: 8885087be2ea61e82b94536e54ca3495b81e12b6f1f67820bb2e21fdde9c8f87

