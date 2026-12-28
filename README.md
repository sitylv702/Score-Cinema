# Score Cinema 1.0

This release uses Android version code 463. The Shield and Phone variants share
`com.niteowltv.player` with the signed M08.4.5 checkpoint (code 462). Install the
matching signed variant directly over the existing app. Keep app storage intact.
Only one variant can be installed on a device at a time.

The approved Option C source and 4K export are in `design/score-cinema/`.
The release checks are under `verification/scorecinema/`. Other design archives,
earlier test reports and historical scripts document previous versions. Some
resource filenames and internal identifiers still use the former name for
compatibility. Signing credentials are separate from this source package.

## Build

Install JDK 17, Android SDK platforms 35 and 36, and Android Build Tools 35.0.0. Set JAVA_HOME and ANDROID_HOME, then run the following command at the source root.

```sh
bash scripts/build-unified.sh
```

The root project builds the two Live TV Android libraries using its Gradle 8.9 wrapper, Android Gradle Plugin 8.7.3, Kotlin 2.0.21, and its original Room annotation processor. The unified project uses its Gradle 8.13 wrapper, Android Gradle Plugin 8.13.2 and Kotlin 2.3.0 to compile On Demand and package the matching Live library from the first stage. The runtime uses Media3 1.8.0 including its OkHttp data source. Both players retain their respective implementation. The Live library carries jsoup 1.24.1. The public repositories in the two settings.gradle files supply build dependencies. The two previous projects' instructions describe their historical standalone builds.

The unsigned APKs are in unified/app/build/outputs/apk/{tv,mobile}/release. Owners with the original Live TV signing credentials can set NITEOWL_KEYSTORE, NITEOWL_KEY_ALIAS, NITEOWL_STORE_PASSWORD, NITEOWL_KEY_PASSWORD and NITEOWL_OUTPUT and run scripts/sign-classic-release.sh from the source root. That script verifies the package, version, alignment and expected original certificate. Recipients can use Android Build Tools zipalign and apksigner with their own key for modified installations on a separate device or profile. A differently signed package cannot update the owner-signed installation in place.

## Install and navigate

Install the signed APK over the existing Live TV app using Android's update prompt or `adb install -r APK_FILENAME`. Removing the old app clears its private data. The separate standalone On Demand package can remain installed. Use Home → ON DEMAND to open its own interface. Back follows the original On Demand navigation stack, then returns to Live TV Home. The original IPTV subscription setup remains under Live TV Settings.

The standalone On Demand package uses a different Android UID and signing identity. It has no interoperable export of its Keystore-encrypted local store. Its local profiles, viewing progress, provider keys, add-ons, and lists remain available in the standalone installation. The unified edition creates its own encrypted On Demand database. A user who previously used Trakt can reconnect the same account and use the existing account import for supported records. User-supplied settings and provider credentials are entered inside On Demand.

## Source and recovery

The combined application source is supplied under GNU GPL version 3. See LICENSE, licensing/, and unified/licenses/. Matching third-party source and notices are in unified/third-party-sources/. The original standalone release packages are in the separate Standalone Recovery folder. Source archives and APKs exclude private signing keys, personal access tokens and IPTV credentials. The original source and UI test fixtures use synthetic data.

The focused emulator route probe is in tests/integration. The baseline upgrade marker and local stream fixture are in tests/performance. User-facing device acceptance belongs to the owner.
