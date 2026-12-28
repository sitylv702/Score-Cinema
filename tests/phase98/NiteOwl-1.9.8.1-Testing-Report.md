# Sports Highlights playback correction • v1.9.8.1

Android TV and mobile debug APKs were built from the approved v1.9.8 source. Package com.niteowltv.player, version code 29. Both APK signer SHA-256 digests match the corresponding approved v1.9.8 APK. Both APKs passed zip alignment checks.

Targeted Android host tests passed: 7 on TV and 7 on mobile. Both flavors exercised automatic handoff of the exact video ID for publisher errors 101 and 150, repeated callbacks, a subsequent selection with a remembered restriction, expiry and internal playback entry, app package priority, browser choice and absence of a supported handler. Existing Highlights tests covered catalog filtering, cache behavior, restoring focus after a viewer return, and the fullscreen and external watch actions. The controlled IFrame JavaScript test also passed. These are targeted tests; the full app regression suite was last run for v1.9.8.

Physical verification pending. On Shield and phone, select a restricted video in a scrolled league row. Confirm the correct video opens in YouTube without confirmation, then press Back and verify the same filter, focused card and scroll position. Select it again to confirm a direct handoff. Try a playable clip to confirm internal playback, and a device with a browser but no YouTube app to confirm browser routing. Publisher account prompts and OS or browser behavior require device testing.

NiteOwl-Mobile-1.9.8.1.apk SHA-256: 8d72a3cbb9d49b76f1d73d31b8692b7f83235425b2afb3dbce4818cdbef48ead

NiteOwl-TV-1.9.8.1.apk SHA-256: c43318e6a4fdc38eaaad6e5041416477720f0020df26f6a8fd3b4bf4db30408b

