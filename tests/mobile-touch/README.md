# NITEOWL TV Mobile 3.0.1 Beta

The mobile flavor uses version code 301 and shares the On Demand presentation assets with the Android TV flavor. Niteowl.tv() selects the phone touch layout or TV remote behavior. Android activities, the two players, data storage and encrypted credentials use the integrated 3.0.0-beta implementation.

Build the mobile flavor with the Gradle wrappers, toolchain, source dependencies and build instructions in the project README. The distributed mobile APK was assembled from the verified 3.0.0-beta Mobile APK by reusing its compiled native implementation, updating the On Demand assets and Android version metadata, aligning the resulting package and signing with the original Live TV certificate.

The mobile browser fixture renders the assets from the signed APK and exercises taps in portrait and landscape using synthetic release data. Run with Python Playwright. TEST_CHROME may be set to an installed Chromium executable.

    python3 tests/mobile-touch/web_fixture.py path/to/mobile.apk

The Android instrumentation test starts the real integrated application, opens On Demand, taps menu and settings controls through the mobile WebView, saves a poster-size preference through the actual profile store and reopens the module. Use the Android SDK setup in tests/integration/build-probe.sh, with tests/mobile-touch as the source directory. Use an isolated test installation for the instrumentation run.

Both Android flavors preserve the package com.niteowltv.player. For mobile upgrades, select the Mobile APK for the device. The original license notices and complete corresponding source are included in this development archive.
