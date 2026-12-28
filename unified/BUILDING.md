# Build NITEOWL On Demand 1.1.2

This Android project produces two APKs. Both use the standalone application ID `com.niteowltv.ondemand` and version code 5. Install the TV flavor on Shield or another Android TV device and the mobile flavor on a phone. The flavors share the same application ID and replace one another on the same device. The Live TV application has a different ID, `com.niteowltv.player`.

## Toolchain

Use JDK 17, the included Gradle 8.13 wrapper, Android SDK Platform 36, Build Tools 35.0.0 or the compatible default selected by Android Gradle Plugin 8.13.2, and Kotlin 2.3.0. Minimum Android API is 24 and the target is 35. This standalone project uses the public Maven repositories listed in settings.gradle. No NDK, FFmpeg kit, MPV kit, provider credentials, Trakt key or Nuvio account is required to build it. The exact third-party runtime source and notice inventory accompanies this project.

Set ANDROID_HOME to the installed Android SDK or set sdk.dir in a local.properties file. From this directory run:

```sh
./gradlew :app:testTvDebugUnitTest :app:assembleTvDebug :app:assembleMobileDebug
```

For release, set NITEOWL_KEY_FILE to the absolute path of a PKCS12 keystore with alias `niteowl-ondemand`, and NITEOWL_KEY_PASSWORD to its password. The package signing configuration uses the same password for the keystore and private key. Use your secret manager or interactive shell input. The release package contains neither secret. A modifiable installation can also be built and installed using your own signing key.

```sh
./gradlew :app:assembleTvRelease :app:assembleMobileRelease
./gradlew :app:runtimeSourceInventory
```

APKs are produced under app/build/outputs/apk/tv/release and app/build/outputs/apk/mobile/release. Android SDK apksigner and aapt can verify the signer and package ID. The uploaded APKs were signed with a dedicated On Demand key. The separate owner recovery files are for future compatible updates. Do not put them into a distributable release.

## Code map

- app/src/main/java/com/nuvio/app contains the adapted Nuvio add-on transport, manifest, catalog, metadata, series and stream parsing code. The GPL notice and upstream revision are in licenses/NOTICES.md.
- app/src/main/java/com/niteowltv/ondemand contains the native integration, encrypted local state, HTTPS phone pairing, Pacific refresh scheduler and Media3 cinema player.
- app/src/main/assets contains the packaged dashboard and artwork. All provider content is requested at runtime. The approved owl and skyline are local assets.
- app/src/tv and app/src/mobile declare each launcher. APKs use the device's Android System WebView for browsing and Media3 for internal playback.
- tests contains additional integration probes. check_aiostreams.py creates disposable third-party QA configurations and removes them when it finishes. The archived evidence can be read without contacting providers. The two JVM unit tests use reserved example domains and make no network requests.
- third-party-sources contains source archives and POMs for resolved Android runtime components. Each published component retains its own license. Empty conflict-resolution artifacts are documented in the inventory.

## Installation and local data

Open the matching signed APK or install with `adb install -r path/to/apk`. On first launch, network access is needed for real catalog data. Settings → Add-ons accepts a configured HTTPS manifest URL. Cinemeta, US Streaming Catalogs and WatchHub start enabled. A configured direct-play add-on may be required for internal video. An official provider link opens the provider's app or website and uses that provider's own access checks.

For QR installation, keep the TV pairing screen open and use the same private network. The QR leads to the temporary HTTPS server on the TV. Compare its SHA-256 certificate fingerprint with the one on the TV, submit the configured URL, and confirm installation on the TV. Some phone or network policies restrict temporary self-signed local certificates. Manual input remains available. Existing installations, favorites, history and progress are stored with Android Keystore protection.


## Trakt environments

Standard builds use the registered NITEOWL public application identifier in Development mode. Users connect their own accounts in Settings. Native tracking is available offline. For a production application approved by Trakt, supply the public production identifier with these Gradle properties.

    ./gradlew -PtraktMode=Production -PtraktProductionClientId=REGISTERED_PUBLIC_ID :app:assembleTvRelease :app:assembleMobileRelease

The mobile device exchange uses the registered public identifier and device code. Personal OAuth tokens are stored in the app's Android Keystore-backed encrypted database. Supply signing credentials from outside the project. Paid subscriptions and private metadata credentials are never bundled.

## Standalone 1.1.1 modules

ReleaseCalendar.kt normalizes native provider data, reads encrypted indexed day pages, and keeps source date precision. ReleaseReminders.kt owns this package's inexact alarms and persistent local notification records. The calendar and discovery interfaces are in release-calendar.js and explore.js. The mobile activity applies system insets to a native frame outside the WebView. CinemaPlayer.kt retains the approved standalone implementation.

MDBList personal-key configuration is enabled for the private Development build. Public distributions should set -PpersonalMetadata=false, the default with -PtraktMode=Production. A public MDBList OAuth integration requires a registered app. This release ships no provider keys or signing credentials. Existing native tracking remains available without Trakt. The approved standalone 1.1.0 release package is the recovery point.

Profiles.kt maps each viewer to private encrypted records inside the existing database. On upgrade the primary profile adopts existing personal keys in place. Every secondary profile receives a UUID. Local profile names and avatars are separate from catalogs, providers, credentials, playback settings and artwork. Profile switching replaces the local WebView document within the current activity, invalidates its request token, and reuses the existing engine and caches. Trakt authorization, imported records, offline queues and release notifications are scoped to each viewer. A single device alarm and daily refresh serve the installation. Run the focused frontend tests with node tests/final_discovery_check.cjs.

## Standalone discovery modules in 1.1.1

The app registry at `app/src/main/assets/services.json` contains the nine dedicated streaming services. The companion `networks.json` records 35 US television-network affiliations, TVmaze identifiers, category memberships and remote logos. `NetworkCatalog.kt` handles paging, selected-network requests, first-season affiliation checks and observed rank movement. `networks.js` presents the network grid, hub and program search. The source includes the original notices and attributed references. The source and APK contain references to remote third-party artwork. The original NITEOWL artwork is included separately.

`ReleaseCalendar.kt` and `ReleaseReminders.kt` handle shared release dates and per-profile reminders. `Profiles.kt` scopes personal records while exposing the same catalog, metadata and add-on settings to all profiles. `FeaturedFeed.kt` selects dated releases on the device and caches the selection. `featured.js` implements the eight-second carousel, focus, touch, and adjacent-image preload. These modules are part of the standalone application. The profile and release-calendar tables use the existing app-private database.

Run the two focused frontend checks from the source root with these commands.

    node tests/final_discovery_check.cjs
    node tests/network_discovery_check.cjs

## Episode and playback providers in 1.1.2

Both flavors share EpisodeResolver, EpisodeIdentity, PlaybackLookup, PlaybackProviders and the existing Nuvio stream transport. The Cinema Player uses the same lookup for source changes and episode selection. Personal libraries connect under Settings → Playback Providers. Use a user-scoped token and an HTTPS server address for Plex or Jellyfin. The official library player handles its own sign-in and entitlement. The optional YouTube Data API integration uses a key supplied on the device. Debrid accounts use individually installed, configured AIOStreams manifests.

The new Android code uses the existing encrypted device store and existing dependency versions. The corresponding source contains no account tokens. Use the v1.1.1 release as the independent recovery baseline for this update.

Run the focused selection checks with the following commands in addition to the Gradle unit tests.

```sh
node tests/episode_selection.cjs
node tests/featured_carousel_check.cjs
node tests/network_discovery_check.cjs
```
