# Android TV On Demand remote checks

The TV flavor overlays its WebView entry page and supplies the Android TV CSS and remote handler. Shared JavaScript calls those handlers only when the TV entry point loads them. Build 301 uses the v3.0.0-beta unified TV application and the original certificate. The mobile flavor retains build 300. The native Live TV code and On Demand player code are unchanged.

Build the application using the root README and scripts/build-unified.sh with the recorded SDK and Gradle versions. The delivered TV APK reuses the verified build 300 compiled code and resources, installs the TV WebView assets and updates the package version, then is ZIP-aligned and signed with the original certificate.

The browser regression uses the assets inside the specified signed APK and a local fixture bridge. Run with Python Playwright and Chromium. Set TEST_CHROME to use an installed Chrome or Chromium executable.

    python3 tests/tv-remote/web_fixture.py path/to/signed-tv.apk

Routes.java is a release instrumentation test. It uses native Android D-pad key events and an isolated Android test installation. It loads synthetic release/calendar data in the test WebView and verifies persistence using the real active-profile store. Build the test APK with the same Android SDK 35 tools as tests/integration/build-probe.sh, substituting tests/tv-remote for the source directory. Sign the instrumentation with the same test-authorized application certificate, then run the following on the disposable emulator.

    adb shell am instrument -w com.niteowl.integration/.Routes

Poster sizes follow the width choices in NuvioTV's LayoutCardSettings.kt. The layouts and focus implementation here are NITEOWL code. Continue Watching uses existing progress and art stored by the app. Catalog art, genres, release years and ratings depend on provider metadata.

https://github.com/NuvioMedia/NuvioTV/blob/main/app/src/main/java/com/nuvio/tv/ui/screens/settings/LayoutCardSettings.kt

## TV build 302

On browsing pages, Back opens the top-left navigation menu with the current tab focused. Back while the menu is open returns to the same native four-card Home activity. Modal dialogs, pickers, expanded calendar cards and title detail screens keep their internal Back behavior. Right from the menu resumes the current section. Profile selection and playback retain their original controls.

Catalog continuations now run as the user approaches a page boundary with the D-pad, a wheel, or scrolling. Queries use the existing provider and filter state. A pending marker can start one request only. Results retain rendered poster nodes and active focus on append. Calendar release batches, date ranges and source pages use the same mechanism; an unavailable source can present an explicit retry. Home branding, card geometry and all native code come from the signed TV build 301.

The focused Android command for this release is:

    adb shell am instrument -w -e phase paging com.niteowl.integration/.Routes

Use the signed build and an isolated emulator with the matching instrumentation. This run exercises the menu, Movies paging and return to all four original Home cards. The desktop WebView fixture exercises pagination through success, exhaustion, an unavailable page and an explicit retry.

On TV streaming service pages, Upcoming releases, New episodes and Season premieres open their service-filtered calendars only on activation. Scrolling and focusing a tab leave the schedule closed.

Run the service button instrumentation with:

    adb shell am instrument -w -e phase service com.niteowl.integration/.Routes

## TV build 303

The TV service calendar has New episodes and Season premieres entry buttons. Selecting a schedule opens its existing filter. Scrolling past the network, service, followed-show and new-TV-release schedule controls leaves the results closed.

Episode rows and the in-player episode menu display the active profile's prior watch status. A partially watched episode offers Return and Start from beginning. The release uses the previous signed APK's compiled resources and unchanged application classes, the updated TV WebView assets, and updated CinemaPlayer methods linked to EpisodeReturn.java. The standard Gradle project contains the corresponding Kotlin and Java sources.

For the native playback instrumentation, generate a local 75-second HLS fixture with ffmpeg, serve its directory on port 8807, and reverse that port on the test emulator. Run the episode phase on a disposable installation.

    ffmpeg -f lavfi -i color=c=blue:size=160x90:rate=10 -t 75 -c:v libx264 -preset ultrafast -g 20 -pix_fmt yuv420p -hls_time 2 -hls_list_size 0 list.m3u8
    python3 -m http.server 8807 --bind 127.0.0.1
    adb reverse tcp:8807 tcp:8807
    adb shell am instrument -w -e phase episode com.niteowl.integration/.Routes

## TV build 304

While browsing on TV, a remote Back press is handled once when the key is released. A held or canceled key and an unavailable WebView callback cannot finish the module. Back from nested tab pages opens the On Demand drawer. A separate Back press from the open drawer returns to the native four-card Home. A downward input near the bottom is remembered while a provider is preparing the next catalog continuation. Only the ON DEMAND card's cinema artwork was replaced on Home. The existing native title remains ON DEMAND.

Run the nested Back and late-pagination checks against the signed TV package:

    adb shell am instrument -w -e phase back304 com.niteowl.integration/.Routes
    TEST_CHROME=/path/to/chrome python3 tests/tv-remote/navigation_304.py path/to/signed-tv.apk

## TV build 308

Back from a service or network subpage returns to its saved parent, including its scroll position and focused control. Back on the service or network category opens the sidebar. The focused Android test uses the packaged On Demand interface, a Disney+ catalog fixture and Android remote key events.

    adb shell am instrument -w -e phase back308 com.niteowl.integration/.Routes
