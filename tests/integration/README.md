# Beta integration checks

Use a disposable emulator. The old and new app and both instrumentation runners must use the same signing certificate on this test device. tests/performance/build-probe.sh creates the upgrade marker runner. tests/integration/build-probe.sh creates the Home card runner. Neither instrumentation APK ships with the app.

1. Apply sports-fixture.patch to a disposable copy of the performance fixture. This changes the five channel labels and their group so the real Sports classifier can select them. Start the fixture with the original tests/performance/fixture.py arguments (the sample MPEG-TS path and port 18783). Use adb reverse tcp:18783 tcp:18783.
2. Install the v2.2.14 APK for the device flavor. Install the two test runners. Run `adb shell am instrument -w -e phase seed com.niteowl.bench/.ReleaseProbe`.
3. Install the corresponding unified signed APK with `adb install -r`. Run `adb shell am instrument -w -e phase verify com.niteowl.bench/.ReleaseProbe`. Retention checks use the original encrypted subscription implementation and read the cached EPG.
4. Open the launcher activity and capture Home with `adb exec-out screencap -p`. Run `adb shell am instrument -w -e fresh true -e frame true com.niteowl.integration/.Routes`. The optional frame check decodes local HLS in a saved MultiView tile. The first-entry assertion expects a profile that has never opened unified On Demand.
5. Repeat the in-place upgrade on a separate disposable profile for the other flavor. The report distinguishes the UI, frame, local data and account-dependent checks.

Media3Check.java verifies direct Live TV field and method references originally resolved from Media3 1.5.1 against 1.8.0. Supply two directories of the respective unzipped Media3 classes.jar files and the Live TV library's classes.jar. Run with ASM on the Java classpath. This check supplements the decoder test.
