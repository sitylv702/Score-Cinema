# NITEOWL TV M08.4.3

This build is for device testing. The application ID remains `com.niteowltv.player`. Android version code 460 follows 459. The rollback source is M08.4.2 at `04b2eb96db6bd5e2e137e2bf987ec29dfcce46dd`. Keep the original signing material separately. It is excluded from the source archive.

## Branding

The exact supplied 1536 × 864 image and its 3840 × 2160 resampling are in `design/option-one/`. Resampling does not recover additional photographic detail. The app bundles sized exports. Wide mastheads use the original owl and lettering side by side. Small marks use the owl alone. The notification mask has an alpha channel so Android can apply its own tint. Android 12 and later use the padded owl for the system splash, while the launch window on earlier versions uses the full mark. The launch window adds no timer. Home retains the original first-draw mechanism, existing ribbon, four card assets and catalog handoff from M08.4.2.

## Continue Watching

For a title with saved progress, Return receives focus as soon as the popup opens. Press OK to continue. Right focuses Start from beginning and Left restores Return. Back or Cancel releases the dialog and returns to the original card. Android Home remembers the title identity through an asynchronous rail refresh. A title without a usable saved position keeps the existing details or next-episode flow. Source selection and profile checks still run in the existing playback path.

## Targeted checks

The Android checks use Robolectric API 35 with native graphics, local release resources and test data. The tests are kept outside the installed APK. Run `SportBrandTest.kt` and `HomeResumeTest.kt` with the player module's Android unit-test classpath. Use the TV release flavor at 1920 × 1080 and with `-Duhd=true` at 3840 × 2160. Use the mobile release flavor at 1296 × 2808. Set environment variable `D` to the test output directory for captures. The launcher and notification checks draw the Android resources in a test canvas. Actual launcher masks and notification tint are device-dependent.

The hands-off launch checks reuse `verification/m0842/FirstFrame.kt` with the new app and assets. Run each case in a fresh JVM with both modules on its test classpath. Include the current local assets and the On Demand providers resource. The tests verify the first Home draw with no key or touch events. The instant-catalog fixture exercises local artwork ordering using synthetic rows.

The Playwright checks exercise the shipped JavaScript and CSS with local fixtures. Each script documents its invocation. OnDemand/observations.json records the logo and avatar checks. Resume/resume-results.json records the popup checks. These tests inspect requests at the native bridge boundary. Playback on a device, provider authentication, streaming and actual seeks remain unverified.

## Device confirmation

Install the correct APK as an update. Keep existing data. On Shield, test both display settings online and offline. Use a fresh launch with no remote input until the first Home view appears. Check the full ribbon, owl, lettering and all four navigation images. ShieldColdLaunch.py is an optional ADB helper. It forces a cold start without clearing data and records the upper part of Home at three times. It does not alter connectivity or display settings. Inspect images as well as the texture measurements.

Repeat on an Android phone. With a movie and episode already in progress, try Home and On Demand. Confirm the gold Return highlight, Right, Left, cancel, Back and focus restoration. Confirm the correct episode, source choice and actual seek. Test Start from beginning on a disposable entry to avoid changing a title you are still watching. Verify a custom avatar and a profile with the default owl.
