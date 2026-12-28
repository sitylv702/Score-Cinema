# M08.4 targeted verification

The files here are test-only. The app does not ship these records or connect to any replay endpoints.

## Home

Run com.niteowltv.ondemand.HandsOff with JUnit 4 and Robolectric API 35, one fresh JVM per scenario. Use the matching release unit-test resources and class path for each flavor. Include both the native player and unified On Demand Kotlin outputs, their internal friend paths, generated BuildConfig and the app resource package. Run M08.3 and M08.4 separately. Use these Java properties.

* -Ddevice=tv or -Ddevice=mobile
* -Dstage=pre for the M08.3 observation or -Dstage=post to enable M08.4 acceptance checks
* -Dscenario=normal for cold, warm, cached activity and HTTP 503
* -Dscenario=pressure, -Dscenario=attach or -Dscenario=slow for the three additional TV cases

Point the environment variable D at a local folder with a feeds subdirectory. Place captured Cinemeta movie and series top catalog JSON responses there as films and shows and a decodable landscape image as films-medium. Replay inputs used during development are identified by SHA-256 in inputs.sha256. The third-party responses and image are external test inputs. Substituting current catalog data changes the workload. No provider account or playlist is needed.

The harness seeds local viewing progress, intercepts schedule, catalog and artwork HTTP requests and drives the Android main looper. It sends no keys, taps or navigation before the row observations. D-pad checks run afterward. The measured samples in startup.csv are host milliseconds from activity entry. A missing value indicates the row was not observed during that run. These are single observations on a software test host and include framework initialization and scheduling. They do not establish real hardware startup times.

## Tuner and Game Day

Compile the tests separately for each flavor. Include app/src/test, verification/m083/Ppv8kTunerTest.kt and RunDay.java. Run RunDay with the simple test class names BroadcastMemoryTest, Ppv8kTunerTest, EliteGameDayTest and, for the TV state-machine cases, DayPreviewTest. RunDay restricts the large Game Day suite to the cases relevant to M08.4. These are controlled state, layout, selection and player tests. They do not play subscriber streams.

For physical confirmation, launch the signed TV build on an idle Shield with existing data. Leave Home untouched and time its four rows. Repeat after returning Home and after a cold launch. Use a separate test profile or test device for an empty library. Preserve the real account and app data. Confirm the selected game continues playing while browsing, Back does not retune, and a verified manual choice is rechecked on a return and after relaunch.
